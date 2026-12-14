"""Operations on the guest-owned ext4 workspace."""

import base64
import hashlib
import io
import os
import shutil
import subprocess
import tempfile
import zipfile
from pathlib import Path
from transcript_pdf import transcript_pdf

ROOT = Path("/mnt-disk/volume")
SCRIPT_ROOT = Path("/workspace")
DEVICE = "/dev/sda"
MAX_FILE = 8 * 1024 * 1024
MAX_TREE = 32 * 1024 * 1024
MAX_ENTRIES = 4096


def command(*args):
    result = subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    if result.returncode:
        raise OSError(result.stderr.strip()[:300] or f"{args[0]} failed")


def path_under(root, name, allow_root=False):
    if name == "." and allow_root:
        return root
    if len(name.encode()) > 1024 or "\\" in name:
        raise ValueError("无效的 Linux 文件路径")
    result = root
    for part in name.split("/"):
        if part in ("", ".", "..", "lost+found") or any(ord(c) < 32 or ord(c) == 127 for c in part):
            raise ValueError("无效的 Linux 文件路径")
        result /= part
        if result.is_symlink():
            raise ValueError("工作区不支持符号链接")
    return result


def seed_defaults(job):
    for name in job["directories"]:
        try:
            directory = path_under(ROOT, name)
        except ValueError:
            continue
        if not directory.exists():
            make_directory(directory)
    for name, content in job["files"].items():
        try:
            target = path_under(ROOT, name)
        except ValueError:
            continue
        if not target.parent.is_dir() or target.exists():
            continue
        with target.open("x", encoding="utf-8") as file:
            file.write(content)
        os.chown(target, 65534, 65534)


def agent_documents(job):
    documents = {}
    for name in job["tracked_documents"]:
        try:
            path = path_under(ROOT, name)
            if path.is_file() and path.stat().st_size <= job["document_limit"]:
                documents[name] = path.read_bytes().decode("utf-8")
        except (ValueError, UnicodeError):
            continue
    return documents


def make_directory(path):
    if not path.exists():
        make_directory(path.parent)
        path.mkdir()
        os.chown(path, 65534, 65534)
    if not path.is_dir():
        raise ValueError("目标不是目录")


def entries(root):
    result = []
    for directory, folders, files in os.walk(root):
        parent = Path(directory)
        folders[:] = sorted(f for f in folders if f != "lost+found" and not (parent / f).is_symlink())
        for name in [*folders, *sorted(files)]:
            current = parent / name
            if current.is_symlink() or not (current.is_file() or current.is_dir()):
                continue
            if len(result) >= MAX_ENTRIES:
                raise ValueError("工作区目录条目过多")
            result.append({"path": str(current.relative_to(root)), "directory": current.is_dir()})
    return result


def replace_tree(destination, content):
    make_directory(destination.parent)
    with tempfile.TemporaryDirectory(dir=destination.parent, prefix=".mantou-write-") as staging:
        replacement = Path(staging) / "project"
        make_directory(replacement)
        with zipfile.ZipFile(io.BytesIO(content)) as archive:
            infos = archive.infolist()
            if len(infos) > MAX_ENTRIES or sum(info.file_size for info in infos) > MAX_TREE:
                raise ValueError("项目文件超出工作区传输限制")
            for info in infos:
                target = path_under(replacement, info.filename.rstrip("/"))
                if info.is_dir():
                    make_directory(target)
                else:
                    make_directory(target.parent)
                    with archive.open(info) as source, target.open("xb") as output:
                        shutil.copyfileobj(source, output)
                    os.chown(target, 65534, 65534)
        if destination.exists():
            destination.rename(Path(staging) / "previous")
        replacement.rename(destination)


def zip_tree(path):
    if not path.is_dir():
        raise ValueError("目标不是目录")
    output = io.BytesIO()
    total = 0
    with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        for item in entries(path):
            name = item["path"]
            if item["directory"]:
                archive.writestr(name + "/", b"")
            else:
                target = path_under(path, name)
                total += target.stat().st_size
                if total > MAX_TREE:
                    raise ValueError("项目文件超出工作区传输限制")
                archive.write(target, name)
    if output.tell() > MAX_TREE:
        raise ValueError("项目压缩包超出工作区传输限制")
    return output.getvalue()


def run_project(job, run_script):
    with tempfile.TemporaryDirectory() as directory:
        scratch = Path(directory)
        os.chown(scratch, 65534, 65534)
        command("mount", "-t", "ext4", "-o", "ro,noload,noatime,nodev,nosuid", DEVICE, str(ROOT))
        try:
            project = path_under(ROOT, job["path"])
            if not project.is_dir():
                raise ValueError("Linux 项目目录不存在")
            total = 0
            for name in job["inputs"]:
                source = path_under(project, name)
                if not source.is_file():
                    raise ValueError(f"输入文件不存在：{name}")
                total += source.stat().st_size
                if total > MAX_FILE:
                    raise ValueError("输入文件总计超过 8 MiB")
                destination = path_under(scratch, name)
                make_directory(destination.parent)
                shutil.copyfile(source, destination)
                os.chown(destination, 65534, 65534)
        finally:
            command("umount", str(ROOT))
        return run_script(job, scratch, take_output=True)


def shell_in_workspace(job, run_shell):
    path = path_under(ROOT, job["path"], allow_root=True)
    if not path.is_dir():
        raise ValueError("Linux 工作目录不存在")
    command("mount", "--bind", str(ROOT), str(SCRIPT_ROOT))
    try:
        result = run_shell(job, SCRIPT_ROOT / path.relative_to(ROOT))
    finally:
        command("umount", str(SCRIPT_ROOT))
    absolute = result["directory"]
    # Only a valid workspace directory can be reused by the next command.
    if absolute == str(SCRIPT_ROOT):
        directory = "."
    elif absolute.startswith(str(SCRIPT_ROOT) + "/"):
        directory = absolute.removeprefix(str(SCRIPT_ROOT) + "/")
    else:
        directory = job["path"]
    try:
        if not path_under(ROOT, directory, allow_root=True).is_dir():
            directory = "."
    except ValueError:
        directory = "."
    result["directory"] = directory
    return result


def transfer(path, destination, move):
    target = path_under(ROOT, destination)
    if not path.exists():
        raise ValueError("源文件或文件夹已不存在")
    if path == target or path in target.parents:
        raise ValueError("不能选择当前项目或其子目录")
    if target.exists():
        raise ValueError("目标目录已存在同名项目")
    if not target.parent.is_dir():
        raise ValueError("目标目录不存在")
    if move:
        path.rename(target)
    else:
        command("cp", "-a", "--", str(path), str(target))


def execute(job, run_script, run_shell):
    ROOT.mkdir(parents=True, exist_ok=True)
    ROOT.parent.chmod(0o700)
    action = job["action"]
    if action == "run_project":
        return run_project(job, run_script)
    readonly = action in ("read", "zip")
    if action == "format":
        command("mke2fs", "-F", "-t", "ext4", "-q", DEVICE)
    options = "noatime,nodev,nosuid" + (",ro,noload" if readonly else "")
    command("mount", "-t", "ext4", "-o", options, DEVICE, str(ROOT))
    result = {"exitCode": 0, "log": "", "output": None}
    try:
        if action == "format":
            os.chown(ROOT, 65534, 65534)
            if "directories" in job:
                seed_defaults(job)
        elif action == "seed":
            seed_defaults(job)
        elif action == "shell":
            result = shell_in_workspace(job, run_shell)
        else:
            path = path_under(ROOT, job["path"], allow_root=action in ("run", "zip"))
            if action == "mkdir":
                make_directory(path)
            elif action == "create":
                if job["directory"]:
                    path.mkdir()
                else:
                    path.touch(exist_ok=False)
                os.chown(path, 65534, 65534)
            elif action == "read":
                if not path.is_file() or path.stat().st_size > MAX_FILE:
                    raise ValueError("请选择 8 MiB 以内的文件")
                result["output"] = base64.b64encode(path.read_bytes()).decode("ascii")
            elif action == "write":
                make_directory(path.parent)
                data = base64.b64decode(job["data"], validate=True)
                if len(data) > MAX_FILE:
                    raise ValueError("文件超过 8 MiB")
                expected = job.get("expected")
                if expected is not None and hashlib.sha256(path.read_bytes()).hexdigest() != expected:
                    raise ValueError("文件已变化，请重新读取后再保存")
                with path.open("wb" if job.get("replace") else "xb") as target:
                    target.write(data)
                os.chown(path, 65534, 65534)
            elif action == "remove":
                if path.is_dir():
                    shutil.rmtree(path) if job.get("recursive") else path.rmdir()
                else:
                    path.unlink()
            elif action in ("move", "copy"):
                transfer(path, job["destination"], move=action == "move")
            elif action == "zip":
                result["output"] = base64.b64encode(zip_tree(path)).decode("ascii")
            elif action == "export_chat_pdf":
                data = transcript_pdf(job["transcript"])
                if len(data) > MAX_FILE:
                    raise ValueError("对话 PDF 超过 8 MiB")
                make_directory(path.parent)
                with path.open("xb") as file:
                    file.write(data)
                os.chown(path, 65534, 65534)
            elif action == "replace_tree":
                if path.exists() and not job.get("replace", True):
                    raise ValueError("目标文件夹已存在")
                replace_tree(path, base64.b64decode(job["data"], validate=True))
            elif action == "run":
                if not path.is_dir():
                    raise ValueError("Linux 工作目录不存在")
                # Only the selected workspace is visible to the unprivileged script.
                command("mount", "--bind", str(path), str(SCRIPT_ROOT))
                try:
                    result = run_script(job, SCRIPT_ROOT)
                finally:
                    command("umount", str(SCRIPT_ROOT))
                if result["exitCode"] == 0 and job.get("output"):
                    output = path_under(path, job["output"])
                    if not output.is_file() or output.stat().st_size > MAX_FILE:
                        raise ValueError("脚本未生成指定文件，或文件超过 8 MiB")
            else:
                raise ValueError("未知的工作区操作")
        if not readonly and result["exitCode"] == 0:
            result["entries"] = entries(ROOT)
            result["documents"] = agent_documents(job)
        return result
    finally:
        command("umount", str(ROOT))

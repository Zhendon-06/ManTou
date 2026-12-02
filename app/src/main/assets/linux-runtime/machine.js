"use strict";

import { WorkspaceDisk } from "./workspace-disk.mjs";

async function startGuest(disk) {
    const response = await fetch("/bin/state.bin");
    if (!response.ok) throw new Error("无法读取 Linux 系统文件");
    const state = await new Response(
        response.body.pipeThrough(new DecompressionStream("gzip"))
    ).arrayBuffer();
    const machine = new V86({
        wasm_path: "/bin/v86.wasm",
        bios: { url: "/bin/seabios.bin" },
        vga_bios: { url: "/bin/vgabios.bin" },
        initial_state: { buffer: state },
        hda: disk,
        memory_size: 192 * 1024 * 1024,
        filesystem: {},
        disable_keyboard: true,
        disable_mouse: true,
        disable_speaker: true,
        autostart: false
    });
    await new Promise((resolve) => machine.add_listener("emulator-ready", resolve));
    return machine;
}

async function runTask(machine, debug) {
    const response = await fetch("/job.json", { cache: "no-store" });
    if (!response.ok) throw new Error("无法读取 Linux 任务");
    await machine.create_file("job.json", new Uint8Array(await response.arrayBuffer()));
    let onSerialByte;
    const completed = new Promise((resolve, reject) => {
        let tail = "";
        onSerialByte = (byte) => {
            tail = (tail + String.fromCharCode(byte)).slice(-96);
            if (debug && byte === 10) console.debug("Linux serial:", tail.trimEnd());
            if (tail.endsWith("MANTOU_JOB_DONE\r\n") || tail.endsWith("MANTOU_JOB_DONE\n")) resolve();
            if (tail.includes("MANTOU_BOOT_ERROR")) reject(new Error("Linux 来宾运行异常"));
        };
    });
    machine.add_listener("serial0-output-byte", onSerialByte);
    try {
        machine.serial0_send("run\n");
        await completed;
    } finally {
        machine.remove_listener("serial0-output-byte", onSerialByte);
    }
    const result = await machine.read_file("result.json");
    if (result.length > 48 * 1024 * 1024) throw new Error("Linux 返回数据超出上限");
    return new TextDecoder("utf-8", { fatal: true }).decode(result);
}

window.addEventListener("message", async (event) => {
    const port = event.ports[0];
    if (!port) return;
    const debug = event.data === "run-debug";
    const reportError = (error) => port.postMessage("!" + String(error).slice(0, 400));
    window.addEventListener("unhandledrejection", (failure) => reportError(failure.reason), { once: true });
    const usingDisk = event.data === "disk";
    const disk = new WorkspaceDisk(usingDisk ? async (page) => {
        const response = await fetch("/disk/" + page, { cache: "no-store" });
        if (!response.ok) throw new Error("无法读取 Linux 工作区磁盘");
        return new Uint8Array(await response.arrayBuffer());
    } : undefined, reportError);
    let machine;
    try {
        machine = await startGuest(disk);
        await machine.run();
    } catch (error) {
        reportError(error);
        return;
    }
    let busy = false;
    port.onmessage = async ({ data }) => {
        if (busy || data !== "run") {
            reportError(new Error("无效的 Linux 任务信号"));
            return;
        }
        busy = true;
        try {
            const text = await runTask(machine, debug);
            for (let offset = 0; offset < text.length; offset += 32768) {
                port.postMessage("+" + text.slice(offset, offset + 32768));
            }
            if (usingDisk) {
                for (const [page, bytes] of disk.dirty) {
                    port.postMessage("@" + page + ":" + btoa(String.fromCharCode(...bytes)));
                }
            }
            port.postMessage("done");
        } catch (error) {
            reportError(error);
        } finally {
            // Read the committed blocks again on the next task and release the task's cache.
            disk.dirty.clear();
            disk.pages.clear();
            busy = false;
        }
    };
    port.postMessage("ready");
}, { once: true });

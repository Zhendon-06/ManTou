"""Write a paginated PDF from trusted app-provided transcript data."""

import io
import itertools
import zlib


def lines(text, width):
    for paragraph in text.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
        line = []
        used = 0
        for char in paragraph.expandtabs(4):
            columns = 1 if char.isascii() else 2
            if used + columns > width:
                yield "".join(line)
                line.clear()
                used = 0
            line.append(char)
            used += columns
        yield "".join(line)


def text_operator(text, size):
    # UniGB-UTF16-H maps Unicode onto the standard simplified Chinese PDF font.
    # ActualText preserves the stored text, including characters outside that font's repertoire.
    original = text.encode("utf-16-be").hex()
    runs = []
    for ascii_text, chars in itertools.groupby(text, str.isascii):
        run = "".join(chars)
        font, encoding = ("F2", "ascii") if ascii_text else ("F1", "utf-16-be")
        runs.append(f"/{font} {size} Tf <{run.encode(encoding).hex()}> Tj")
    return f"/Span << /ActualText <FEFF{original}> >> BDC {' '.join(runs)} EMC"


def transcript_pdf(transcript):
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"",
        b"<< /Type /Font /Subtype /Type0 /BaseFont /STSong-Light /Encoding /UniGB-UTF16-H /DescendantFonts [4 0 R] >>",
        b"<< /Type /Font /Subtype /CIDFontType0 /BaseFont /STSong-Light "
        b"/CIDSystemInfo << /Registry (Adobe) /Ordering (GB1) /Supplement 4 >> "
        b"/FontDescriptor 5 0 R /DW 1000 /W [1 95 500] >>",
        b"<< /Type /FontDescriptor /FontName /STSong-Light /Flags 6 /FontBBox [-25 -254 1000 880] "
        b"/ItalicAngle 0 /Ascent 880 /Descent -120 /CapHeight 700 /StemV 80 >>",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Courier >>",
    ]
    pages = []
    content = []

    def add_page():
        title = text_operator("ManTou 对话记录", 17)
        footer = text_operator(f"第 {len(pages) + 1} 页", 9)
        body = " T*\n".join(text_operator(line, 11) for line in content)
        stream = zlib.compress((
            f"BT 44 786 Td {title} ET\n"
            f"BT 15 TL 44 753 Td {body} ET\n"
            f"BT 44 36 Td {footer} ET\n"
        ).encode("ascii"))
        page_id = len(objects) + 1
        pages.append(page_id)
        objects.append(
            f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
            f"/Resources << /Font << /F1 3 0 R /F2 6 0 R >> >> /Contents {page_id + 1} 0 R >>".encode("ascii")
        )
        objects.append(f"<< /Length {len(stream)} /Filter /FlateDecode >>\nstream\n".encode("ascii") + stream + b"\nendstream")
        content.clear()

    for line in lines(transcript, 76):
        content.append(line)
        if len(content) == 46:
            add_page()
    if content or not pages:
        add_page()
    kids = " ".join(f"{page} 0 R" for page in pages)
    objects[1] = f"<< /Type /Pages /Count {len(pages)} /Kids [{kids}] >>".encode("ascii")

    pdf = io.BytesIO()
    pdf.write(b"%PDF-1.7\n%\xe2\xe3\xcf\xd3\n")
    offsets = [0]
    for index, obj in enumerate(objects, start=1):
        offsets.append(pdf.tell())
        pdf.write(f"{index} 0 obj\n".encode("ascii") + obj + b"\nendobj\n")
    xref = pdf.tell()
    pdf.write(f"xref\n0 {len(offsets)}\n0000000000 65535 f \n".encode("ascii"))
    for offset in offsets[1:]:
        pdf.write(f"{offset:010d} 00000 n \n".encode("ascii"))
    pdf.write(
        f"trailer\n<< /Size {len(offsets)} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode("ascii")
    )
    return pdf.getvalue()

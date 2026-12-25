#!/usr/bin/env python3
"""글자만 든 합성 시험 PDF를 만든다. 표준 라이브러리만 쓴다.

쓰는 법: python3 tools/make_test_pdf.py <쪽 수> <출력 파일>
쪽마다 "Page n" 제목과 줄 글이 있고 기본 글꼴 Helvetica만 쓴다(글꼴을 넣지 않음).
만든 PDF는 저장소에 올리지 않는다.
"""

import sys

LINES_PER_PAGE = 40


def page_content(number: int) -> bytes:
    lines = [f"BT /F1 24 Tf 72 740 Td (Page {number}) Tj ET"]
    for row in range(LINES_PER_PAGE):
        y = 700 - row * 16
        lines.append(f"BT /F1 10 Tf 72 {y} Td (Synthetic test page {number}, line {row + 1}.) Tj ET")
    return "\n".join(lines).encode("ascii")


def build(pages: int) -> bytes:
    # 객체 번호: 1 카탈로그, 2 쪽 묶음, 3 글꼴, 그 뒤로 쪽마다 쪽 객체와 내용 객체 둘
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        None,
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
    ]
    kids = []
    for number in range(1, pages + 1):
        page_id = len(objects) + 1
        content_id = page_id + 1
        kids.append(f"{page_id} 0 R")
        objects.append(
            f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] "
            f"/Resources << /Font << /F1 3 0 R >> >> /Contents {content_id} 0 R >>".encode("ascii")
        )
        content = page_content(number)
        objects.append(b"<< /Length %d >>\nstream\n" % len(content) + content + b"\nendstream")
    objects[1] = f"<< /Type /Pages /Kids [{' '.join(kids)}] /Count {pages} >>".encode("ascii")

    out = bytearray(b"%PDF-1.4\n")
    offsets = []
    for index, body in enumerate(objects, start=1):
        offsets.append(len(out))
        out += b"%d 0 obj\n" % index + body + b"\nendobj\n"
    xref = len(out)
    out += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objects) + 1)
    for offset in offsets:
        out += b"%010d 00000 n \n" % offset
    out += b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(objects) + 1, xref)
    return bytes(out)


def main() -> None:
    if len(sys.argv) != 3 or not sys.argv[1].isdigit() or int(sys.argv[1]) < 1:
        sys.exit("쓰는 법: python3 tools/make_test_pdf.py <쪽 수(1 이상)> <출력 파일>")
    with open(sys.argv[2], "wb") as f:
        f.write(build(int(sys.argv[1])))


if __name__ == "__main__":
    main()

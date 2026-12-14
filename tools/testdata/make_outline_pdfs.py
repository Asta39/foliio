"""Writes the PDF fixtures for PdfOutlineTest: same outline, two file layouts.

classic.pdf     classic xref table, uncompressed objects
compressed.pdf  xref stream (PNG predictor 12) with outline objects inside an object stream
Run: python3 tools/testdata/make_outline_pdfs.py
"""
import os, zlib

OUT = os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "test", "resources", "pdf")
N_PAGES = 6

def utf16(s):
    return "<FEFF" + s.encode("utf-16-be").hex().upper() + ">"

def objects():
    """Object number -> body. 1 catalog, 2 pages, 3.. pages, then outline."""
    o = {}
    first_page = 3
    page_ids = list(range(first_page, first_page + N_PAGES))
    o[1] = "<< /Type /Catalog /Pages 2 0 R /Outlines 20 0 R /Names << /Dests 30 0 R >> >>"
    o[2] = "<< /Type /Pages /Kids [%s] /Count %d >>" % (" ".join("%d 0 R" % p for p in page_ids), N_PAGES)
    for p in page_ids:
        o[p] = "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] >>"
    # Outline: Preface (page 1, /Dest array) ; Part One (page 2, GoTo action) > Chapter 1 (named dest "ch1" -> page 3),
    #          Chapter 2 (escaped literal title, page 4) ; Épilogue (UTF-16 title, page 6)
    o[20] = "<< /Type /Outlines /First 21 0 R /Last 25 0 R /Count 5 >>"
    o[21] = "<< /Title (Preface) /Parent 20 0 R /Next 22 0 R /Dest [%d 0 R /Fit] >>" % page_ids[0]
    o[22] = "<< /Title (Part One) /Parent 20 0 R /Prev 21 0 R /Next 25 0 R /First 23 0 R /Last 24 0 R /Count 2 /A << /S /GoTo /D [%d 0 R /XYZ 0 400 0] >> >>" % page_ids[1]
    o[23] = "<< /Title (Chapter 1) /Parent 22 0 R /Next 24 0 R /Dest (ch1) >>"
    o[24] = "<< /Title (Chapter 2: \\(the \\\\ middle\\)) /Parent 22 0 R /Prev 23 0 R /Dest [%d 0 R /Fit] >>" % page_ids[3]
    o[25] = "<< /Title %s /Parent 20 0 R /Prev 22 0 R /Dest [%d 0 R /Fit] >>" % (utf16("Épilogue"), page_ids[5])
    o[30] = "<< /Names [(ch1) [%d 0 R /Fit]] >>" % page_ids[2]
    return o

def classic(path):
    o = objects(); out = bytearray(b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n"); offs = {}
    for n in sorted(o):
        offs[n] = len(out); out += ("%d 0 obj\n%s\nendobj\n" % (n, o[n])).encode("latin-1")
    size = max(o) + 1; x = len(out)
    out += b"xref\n0 %d\n0000000000 65535 f \n" % size
    for n in range(1, size):
        out += (b"%010d 00000 n \n" % offs[n]) if n in offs else b"0000000000 65535 f \n"
    out += b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (size, x)
    open(path, "wb").write(out)

def compressed(path):
    o = objects()
    packed = [n for n in sorted(o) if n >= 20]          # outline + name tree go in an object stream
    plain = [n for n in sorted(o) if n < 20]
    out = bytearray(b"%PDF-1.5\n%\xe2\xe3\xcf\xd3\n"); entries = {}
    for n in plain:
        entries[n] = (1, len(out), 0); out += ("%d 0 obj\n%s\nendobj\n" % (n, o[n])).encode("latin-1")
    body = b""; header = []
    for i, n in enumerate(packed):
        header.append("%d %d" % (n, len(body))); body += o[n].encode("latin-1") + b"\n"
        entries[n] = (2, 40, i)
    head = (" ".join(header) + "\n").encode()
    data = zlib.compress(head + body)
    entries[40] = (1, len(out), 0)
    out += b"40 0 obj\n<< /Type /ObjStm /N %d /First %d /Filter /FlateDecode /Length %d >>\nstream\n" % (len(packed), len(head), len(data))
    out += data + b"\nendstream\nendobj\n"
    xref_num = 41; size = xref_num + 1
    entries[xref_num] = (1, len(out), 0)
    w = (1, 4, 2); rows = b""; prev = bytes(sum(w))
    for n in range(size):
        t, a, b = entries.get(n, (0, 0, 0))
        row = bytes([t]) + a.to_bytes(4, "big") + b.to_bytes(2, "big")
        rows += b"\x02" + bytes((row[i] - prev[i]) & 0xFF for i in range(len(row)))  # PNG "Up"
        prev = row
    data = zlib.compress(rows)
    x = len(out)
    out += (b"%d 0 obj\n<< /Type /XRef /Size %d /W [1 4 2] /Root 1 0 R /Filter /FlateDecode "
            b"/DecodeParms << /Columns 7 /Predictor 12 >> /Length %d >>\nstream\n" % (xref_num, size, len(data)))
    out += data + b"\nendstream\nendobj\nstartxref\n%d\n%%%%EOF\n" % x
    open(path, "wb").write(out)

os.makedirs(OUT, exist_ok=True)
classic(os.path.join(OUT, "classic.pdf"))
compressed(os.path.join(OUT, "compressed.pdf"))
open(os.path.join(OUT, "not-a-pdf.pdf"), "wb").write(b"%PDF-1.4\nthis file is truncated")
print("ok")

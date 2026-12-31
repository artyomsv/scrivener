import io, subprocess, sys, time, zlib, struct, resource, os
from PIL import Image
from tests.pdfs import pdf, stream
Image.MAX_IMAGE_PIXELS = None
kind, million = sys.argv[1], int(sys.argv[2])
if len(sys.argv) < 4: # the picture is made in a process of its own, else its peak counts for the worker
    subprocess.run([sys.executable, "-B", *sys.argv, "make"], check=True)
    w = int((million * 1e6 / 1.4142) ** 0.5); h = int(million * 1e6 / w); path = f"/tmp/{kind}.pdf"
else:
    w = int((million * 1e6 / 1.4142) ** 0.5); h = int(million * 1e6 / w)
    mode = "1" if kind in ("fax", "jbig2") else "RGB" if "rgb" in kind or "mask" in kind else "L"
    def saved(form, mode=mode, **m):
        one = Image.new(mode, (w, h), 255 if mode in "1L" else "white"); one.paste(0 if mode in "1L" else "black", (0, 0, w, h // 3))
        f = io.BytesIO(); one.save(f, form, **m); return f.getvalue()
    def flate(mode):
        row = {"L": 1, "RGB": 3, "RGB16": 6}[mode] * w; z = zlib.compressobj(1); half = h // 2
        return b"".join([z.compress(bytes(row)) for _ in range(half)] + [z.compress(b"\xff" * row) for _ in range(h - half)]) + z.flush()
    def image(data, name, mode, more=""):
        space = "/DeviceRGB" if mode == "RGB" else "/DeviceGray"
        return stream(data, f"/Type /XObject /Subtype /Image /Width {w} /Height {h} /ColorSpace {space} /BitsPerComponent {1 if mode == '1' else 8} /Filter /{name} {more}")
    objects = {}
    if kind in ("fax", "jbig2"):
        tiff = saved("TIFF", compression="group4", tiffinfo={278: h})
        with Image.open(io.BytesIO(tiff)) as t: at, size = t.tag_v2[273], t.tag_v2[279]
        assert len(at) == 1; fax = tiff[at[0]: at[0] + size[0]]
        if kind == "fax": objects[10] = image(fax, "CCITTFaxDecode", "1", f"/DecodeParms << /K -1 /Columns {w} /Rows {h} >>")
        else:
            seg = lambda n, k, d: struct.pack(">IBBBI", n, k, 0, 1, len(d)) + d
            s = struct.pack(">II", w, h)
            objects[10] = image(seg(0, 48, s + bytes(8) + b"\0\0\0") + seg(1, 38, s + bytes(8) + b"\0\1" + fax) + seg(2, 49, b""), "JBIG2Decode", "1")
    elif kind == "jpegcmyk": objects[10] = image(saved("JPEG", "CMYK"), "DCTDecode", "RGB").replace(b"DeviceRGB", b"DeviceCMYK")
    elif kind.startswith("jpeg"): objects[10] = image(saved("JPEG"), "DCTDecode", mode)
    elif kind == "deep": objects[10] = image(flate("RGB16"), "FlateDecode", "RGB").replace(b"Component 8", b"Component 16")
    elif kind == "jpxrgba": objects[10] = image(saved("JPEG2000", "RGBA"), "JPXDecode", "RGB")
    elif kind.startswith("jpx"): objects[10] = image(saved("JPEG2000"), "JPXDecode", mode)
    elif kind == "mask": objects[10] = image(flate("RGB"), "FlateDecode", "RGB", "/SMask 11 0 R"); objects[11] = image(flate("L"), "FlateDecode", "L")
    else: objects[10] = image(flate(mode), "FlateDecode", mode)
    objects[12] = stream(os.urandom(45_000_000), "/Type /XObject /Subtype /Form /BBox [0 0 1 1]")
    path = f"/tmp/{kind}.pdf"; open(path, "wb").write(pdf(b"500 0 0 700 20 20 cm /X10 Do", "", objects, (10, 12)))
    if kind == "jpegcmyk":
        raw = open(path, "rb").read(); at = raw.index(b"\xff\xd8"); one = Image.open(io.BytesIO(raw[at:])); print("REAL", one.mode, one.size, b"/DeviceCMYK" in raw)
    sys.exit()
t = time.monotonic()
one = subprocess.Popen([sys.executable, "-B", "-m", "docproc.image_worker", path, "1", "-1", "100000000", "2000", str(2 << 30)], stdout=subprocess.PIPE)
out = one.stdout.read(); _, code, used = os.wait4(one.pid, 0); peak = used.ru_maxrss // 1024
said = out.split(b"\n")[1][:24] if out.count(b"\n") > 1 else b"-"
print(f"SIZE {kind} {million} M {w}x{h} file {os.path.getsize(path)} exit {code} {said} {time.monotonic() - t:.1f} s {peak} MiB", flush=True)

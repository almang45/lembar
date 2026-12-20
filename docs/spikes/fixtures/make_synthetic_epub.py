"""Generate a synthetic EPUB 3 shaped like an lncrawl export (one spine file per chapter).

All text is generated here, so the output is free of copyright. Usage:
    python3 make_synthetic_epub.py OUT.epub CHAPTERS PARAGRAPHS_PER_CHAPTER
"""

import random
import sys
import zipfile

SYLLABLES = "ba bi bu ka ki ku la li lu ma mi mu na ni nu pa pi pu ra ri ru sa si su ta ti tu ja ng an en in on".split()


def paragraph(rng: random.Random, chapter: int, index: int) -> str:
    # Random syllable words compress about as badly as prose, so Readium positions match a real novel.
    words = ["".join(rng.choice(SYLLABLES) for _ in range(rng.randint(1, 4))) for _ in range(60)]
    return f"<p>[{chapter}.{index}] " + " ".join(words) + ".</p>"


def chapter_xhtml(chapter: int, paragraphs: int) -> str:
    rng = random.Random(chapter)
    body = "\n".join(paragraph(rng, chapter, i) for i in range(1, paragraphs + 1))
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n<!DOCTYPE html>\n'
        '<html xmlns="http://www.w3.org/1999/xhtml" lang="id"><head>'
        f"<title>Bab {chapter}</title></head><body><h1>Bab {chapter}</h1>\n{body}\n</body></html>"
    )


def build(out: str, chapters: int, paragraphs: int) -> None:
    names = [f"chapter_{n:05d}.xhtml" for n in range(1, chapters + 1)]
    manifest = "\n".join(
        f'<item id="c{n}" href="{name}" media-type="application/xhtml+xml"/>' for n, name in enumerate(names, 1)
    )
    spine = "\n".join(f'<itemref idref="c{n}"/>' for n in range(1, chapters + 1))
    nav_items = "\n".join(f'<li><a href="{name}">Bab {n}</a></li>' for n, name in enumerate(names, 1))
    opf = f"""<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
<dc:identifier id="uid">urn:uuid:00000000-0000-4000-8000-{chapters:012d}</dc:identifier>
<dc:title>Synthetic Novel ({chapters} chapters)</dc:title>
<dc:language>id</dc:language>
<meta property="dcterms:modified">2026-01-01T00:00:00Z</meta>
</metadata>
<manifest>
<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
{manifest}
</manifest>
<spine>
{spine}
</spine>
</package>"""
    nav = (
        '<?xml version="1.0" encoding="utf-8"?>\n<!DOCTYPE html>\n'
        '<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>TOC</title>'
        f'</head><body><nav epub:type="toc"><ol>\n{nav_items}\n</ol></nav></body></html>'
    )
    container = (
        '<?xml version="1.0"?>\n<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">'
        '<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>'
        "</rootfiles></container>"
    )
    with zipfile.ZipFile(out, "w") as z:
        # The mimetype entry must come first and be stored uncompressed (OCF spec).
        z.writestr(zipfile.ZipInfo("mimetype"), "application/epub+zip", compress_type=zipfile.ZIP_STORED)
        z.writestr("META-INF/container.xml", container, compress_type=zipfile.ZIP_DEFLATED)
        z.writestr("OEBPS/content.opf", opf, compress_type=zipfile.ZIP_DEFLATED)
        z.writestr("OEBPS/nav.xhtml", nav, compress_type=zipfile.ZIP_DEFLATED)
        for n, name in enumerate(names, 1):
            z.writestr(f"OEBPS/{name}", chapter_xhtml(n, paragraphs), compress_type=zipfile.ZIP_DEFLATED)


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    build(sys.argv[1], int(sys.argv[2]), int(sys.argv[3]))

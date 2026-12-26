"""페이지에 쓰는 글자만 담은 글꼴 두 개를 fonts/에 만듦. 글을 고친 뒤 다시 실행함.

python3 tools/fonts.py <SUITE-ExtraBold.woff2> <PretendardVariable.woff2>   (fonttools, brotli 필요)
"""
import pathlib, re, sys
from fontTools import subset
from fontTools.ttLib import TTFont

root = pathlib.Path(__file__).parent.parent
page = ''.join((root / name).read_text() for name in ('index.html', 'manual.html'))
every = set(re.sub(r'<style.*?</style>', '', page, flags=re.S)) | set(map(chr, range(32, 127)))
heads = set(''.join(re.findall(r'<h[123][^>]*>(.*?)</h[123]>', page, re.S))) | set(map(chr, range(32, 127)))
for source, chars, out, name in ((sys.argv[1], heads, 'display', 'HLS Display'), (sys.argv[2], every, 'body', 'HLS Body')):
    font = TTFont(source)
    missing = [c for c in chars if ord(c) not in font.getBestCmap() and c.isprintable()]
    if missing: print(name, '글꼴에 없는 글자:', missing)
    options = subset.Options(flavor='woff2', layout_features=['kern', 'liga', 'calt', 'ccmp', 'locl', 'mark'])
    cut = subset.Subsetter(options); cut.populate(unicodes=map(ord, chars)); cut.subset(font)
    # 예약된 글꼴 이름은 고친 글꼴에 쓰지 못함(OFL)
    for record in list(font['name'].names):
        if record.nameID in (1, 3, 4, 6, 16, 25): font['name'].setName(name.replace(' ', '') if record.nameID in (6, 25) else name, record.nameID, record.platformID, record.platEncID, record.langID)
    font.flavor = 'woff2'; font.save(root / 'fonts' / f'{out}.woff2')

import re, sys, os

# Writes values-<lang>/strings.xml for the library and setup modules from tools/i18n/<lang>.txt
# (lines: key|text; plurals: @key|one=…|other=…), in the order of the English strings and skipping
# translatable="false" ones. English (values) and Ukrainian (values-uk) are edited by hand.
# Run from the repository root: python3 tools/i18n/generate.py
TR = os.path.dirname(os.path.abspath(__file__))
MODULES = ['feature/library', 'feature/setup']
LANGS = ['de','fr','es','pt','it','pl','cs','ro','be','ja','zh']

def esc(t, lang):
    t = t.replace('&','&amp;').replace('<','&lt;').replace('>','&gt;').replace('\\',"\\\\").replace("'", "\\'").replace('"','\\"')
    if t.startswith('@') or t.startswith('?'): t = '\\' + t
    if lang == 'fr':
        t = re.sub(r' ([:?!»;])', ' \\1', t).replace('« ', '« ')
    return t

for lang in LANGS:
    tr, pl = {}, {}
    for line in open(f'{TR}/{lang}.txt', encoding='utf-8'):
        line = line.rstrip('\n')
        if not line: continue
        k, v = line.split('|', 1)
        if k.startswith('@'):
            pl[k[1:]] = dict(p.split('=', 1) for p in v.split('|'))
        else:
            tr[k] = v
    used = set()
    for m in MODULES:
        en = open(f'{m}/src/main/res/values/strings.xml', encoding='utf-8').read()
        out = ['<?xml version="1.0" encoding="utf-8"?>', '<resources>']
        missing = []
        for kind, key, attrs in re.findall(r'<(string|plurals) name="([^"]+)"([^>]*)>', en):
            if 'translatable="false"' in attrs: continue
            if kind == 'string':
                if key not in tr: missing.append(key); continue
                out.append(f'    <string name="{key}">{esc(tr[key], lang)}</string>'); used.add(key)
            else:
                if key not in pl: missing.append('@' + key); continue
                out.append(f'    <plurals name="{key}">')
                for q, v in pl[key].items(): out.append(f'        <item quantity="{q}">{esc(v, lang)}</item>')
                out.append('    </plurals>'); used.add('@' + key)
        out.append('</resources>')
        d = f'{m}/src/main/res/values-{lang}'
        os.makedirs(d, exist_ok=True)
        open(f'{d}/strings.xml', 'w', encoding='utf-8').write('\n'.join(out) + '\n')
        if missing: print(lang, m, 'MISSING', missing)
    extra = set(tr) - used - {'library_title'} | ({'@'+k for k in pl} - used)
    if extra: print(lang, 'UNUSED', sorted(extra))
print('done')

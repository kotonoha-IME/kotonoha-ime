"""Use relative Python source labels in an unsigned release APK before alignment/signing."""
import argparse
import hashlib
import io
import json
import marshal
from pathlib import Path
import sys
import types
import zipfile

def relative_code(code, filename):
    return code.replace(co_filename=filename, co_consts=tuple(
        relative_code(value, filename) if isinstance(value, types.CodeType) else value
        for value in code.co_consts))

def normalized_signature(code):
    def value(item):
        if isinstance(item, types.CodeType):
            return normalized_signature(item)
        if isinstance(item, tuple):
            return tuple(value(x) for x in item)
        return item
    fields = ('co_argcount','co_posonlyargcount','co_kwonlyargcount','co_nlocals',
              'co_stacksize','co_flags','co_code','co_names','co_varnames','co_freevars',
              'co_cellvars','co_name','co_qualname','co_firstlineno','co_linetable','co_exceptiontable')
    return tuple(getattr(code, key) for key in fields) + (tuple(value(x) for x in code.co_consts),)

def normalize(apk):
    if sys.version_info[:2] != (3, 13):
        raise ValueError('Use the CPython 3.13 build interpreter')
    apk = Path(apk)
    with zipfile.ZipFile(apk) as original:
        if original.testzip() is not None:
            raise ValueError('Corrupt unsigned APK')
        if any(name.startswith('META-INF/') and name.endswith(('.RSA','.DSA','.EC','.SF')) for name in original.namelist()):
            raise ValueError('Normalize before APK signing')
        raw_app = original.read('assets/chaquopy/app.imy')
        app = io.BytesIO()
        with zipfile.ZipFile(io.BytesIO(raw_app)) as before, zipfile.ZipFile(app,'w') as after:
            for entry in before.infolist():
                raw = before.read(entry)
                if entry.filename.endswith('.pyc'):
                    code = marshal.loads(raw[16:])
                    updated = relative_code(code, entry.filename[:-1])
                    assert normalized_signature(code) == normalized_signature(updated)
                    raw = raw[:16] + marshal.dumps(updated)
                after.writestr(entry, raw)
        new_app = app.getvalue()
        build = json.loads(original.read('assets/chaquopy/build.json'))
        assert build['assets']['app.imy'] == hashlib.sha1(raw_app).hexdigest()
        build['assets']['app.imy'] = hashlib.sha1(new_app).hexdigest()
        replacements = {'assets/chaquopy/app.imy':new_app,
                        'assets/chaquopy/build.json':(json.dumps(build,indent=4)+'\n').encode('utf8')}
        temporary = apk.with_suffix('.normalized.tmp')
        with zipfile.ZipFile(temporary,'w') as target:
            for entry in original.infolist():
                target.writestr(entry,replacements.get(entry.filename,original.read(entry)))
    with zipfile.ZipFile(temporary) as checked:
        assert checked.testzip() is None
        assert json.loads(checked.read('assets/chaquopy/build.json'))['assets']['app.imy'] == hashlib.sha1(checked.read('assets/chaquopy/app.imy')).hexdigest()
    temporary.replace(apk)

if __name__ == '__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('unsigned_apk',type=Path)
    normalize(parser.parse_args().unsigned_apk)

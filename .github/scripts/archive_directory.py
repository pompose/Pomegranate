"""Archive a complete app directory without macOS Finder metadata."""
from pathlib import Path
import shutil
import struct
import sys
import zipfile


def archive_directory(source, destination):
    source = Path(source)
    if not source.is_dir():
        raise FileNotFoundError(source)
    with zipfile.ZipFile(destination, 'w', zipfile.ZIP_DEFLATED) as archive:
        for path in sorted(source.rglob('*')):
            relative = path.relative_to(source.parent)
            if any(part in {'.DS_Store', '__MACOSX'} or part.startswith('._') for part in relative.parts):
                continue
            if path.is_file():
                # ZIP's default local time loses odd seconds and shifts across time zones.
                # Preserve the AOT classpath timestamps for Unix and Windows extractors.
                info = zipfile.ZipInfo.from_file(path, relative.as_posix())
                info.compress_type = zipfile.ZIP_DEFLATED
                mtime = path.stat().st_mtime_ns
                filetime = mtime // 100 + 116444736000000000
                info.extra = struct.pack('<HHBI', 0x5455, 5, 1, mtime // 1000000000)
                info.extra += struct.pack('<HHIHHQQQ', 0x000A, 32, 0, 1, 24, filetime, filetime, filetime)
                with path.open('rb') as src, archive.open(info, 'w') as dst:
                    shutil.copyfileobj(src, dst)


if __name__ == '__main__':
    archive_directory(sys.argv[1], sys.argv[2])

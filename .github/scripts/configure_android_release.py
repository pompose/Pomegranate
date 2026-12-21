"""Build an unsigned arm64 APK. The release job signs it after native optimization."""
from pathlib import Path


if __name__ == '__main__':
    module = Path('androidApp/module.yaml')
    text = module.read_text()
    if text.count('\n  android:\n') != 1:
        raise ValueError('Expected one Android settings block')
    if '\n    signing:' in text or '\n    abiFilters:' in text:
        raise ValueError('Android signing or ABI filters are already configured')
    module.write_text(text.replace(
        '\n  android:\n',
        '\n  android:\n    abiFilters: [arm64-v8a]\n',
        1,
    ))

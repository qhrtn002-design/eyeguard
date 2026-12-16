"""APK 안의 64비트 네이티브 라이브러리가 16KB 페이지 기기에서 동작하는지 검사한다.

구글 플레이는 Android 15 이상을 target하는 앱에 16KB 페이지 크기 지원을 요구한다.
64비트(arm64-v8a, x86_64) .so 파일의 LOAD 세그먼트가 16KB(16384) 이상으로 정렬돼 있어야 한다.

사용법: python scripts/check_16kb.py path/to/app.apk
"""
import struct
import sys
import zipfile

PAGE = 16384
PT_LOAD = 1


def load_alignments(elf: bytes) -> list[int]:
    if elf[:4] != b"\x7fELF":
        return []
    is64 = elf[4] == 2
    if is64:
        phoff = struct.unpack_from("<Q", elf, 0x20)[0]
        phentsize, phnum = struct.unpack_from("<HH", elf, 0x36)
        align_at, align_fmt = 0x30, "<Q"
    else:
        phoff = struct.unpack_from("<I", elf, 0x1C)[0]
        phentsize, phnum = struct.unpack_from("<HH", elf, 0x2A)
        align_at, align_fmt = 0x1C, "<I"
    out = []
    for k in range(phnum):
        base = phoff + k * phentsize
        if struct.unpack_from("<I", elf, base)[0] == PT_LOAD:
            out.append(struct.unpack_from(align_fmt, elf, base + align_at)[0])
    return out


def main(apk: str) -> int:
    bad = []
    with zipfile.ZipFile(apk) as z:
        libs = [i for i in z.infolist() if i.filename.endswith(".so")]
        for info in libs:
            if not any(abi in info.filename for abi in ("arm64-v8a", "x86_64")):
                continue  # 32비트 라이브러리는 16KB 기기에서 쓰이지 않는다
            aligns = load_alignments(z.read(info.filename))
            ok = bool(aligns) and min(aligns) >= PAGE
            print(f"{'OK  ' if ok else 'FAIL'} {info.filename} (LOAD align {sorted(set(aligns))})")
            if not ok:
                bad.append(info.filename)
    if bad:
        print(f"\n16KB 페이지 미지원 라이브러리 {len(bad)}개. 해당 라이브러리를 최신 버전으로 올려야 합니다.")
        return 1
    print("\n모든 64비트 네이티브 라이브러리가 16KB 페이지를 지원합니다.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))

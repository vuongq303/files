import errno
import fcntl
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile


# Linux UAPI constants. Some Python builds omit these names from fcntl.
F_ADD_SEALS = getattr(fcntl, "F_ADD_SEALS", 1033)
SEALS = 0x01 | 0x02 | 0x04 | 0x08  # Seal, shrink, grow, write.


def run_menu(cli, root, fd, destination, mode_lines, selection_lines):
    input_lines = [
        "2",
        f"/proc/self/fd/{fd}",
        "1",
        "0",
        str(destination),
        "1",
        *mode_lines,
        "1",
        *selection_lines,
        "0",
    ]
    executed = subprocess.run(
        [cli], input="\n".join(input_lines) + "\n", text=True, encoding="utf-8",
        stdout=subprocess.PIPE, stderr=subprocess.PIPE, cwd=root, pass_fds=(fd,),
        timeout=25,
    )
    transcript = executed.stdout + "\n" + executed.stderr
    if executed.returncode != 0:
        raise RuntimeError(f"Menu exited with {executed.returncode}:\n{transcript}")
    return transcript


def session_path(destination, transcript):
    sessions = list(destination.glob("recovery-*"))
    if len(sessions) != 1 or not sessions[0].is_dir():
        raise RuntimeError(f"Expected one dated output session in {destination}: {sessions}\n{transcript}")
    return sessions[0]


def require_contents(path, expected, transcript):
    if not path.is_file() or hashlib.sha256(path.read_bytes()).digest() != hashlib.sha256(expected).digest():
        raise RuntimeError(f"Missing or unexpectedly modified output {path}\n{transcript}")


def exercise(cli, fixture_writer, workdir, fd):
    with tempfile.TemporaryDirectory(prefix="menu-recovery-", dir=workdir) as directory:
        root = Path(directory)
        subprocess.run([fixture_writer, "menu_fixture"], cwd=root, timeout=25, check=True)
        source = root / "nguồn NTFS.raw"
        source_bytes = source.read_bytes()
        original_digest = hashlib.sha256(source_bytes).digest()

        with os.fdopen(os.dup(fd), "wb") as handle:
            handle.write(source_bytes)
        fcntl.fcntl(fd, F_ADD_SEALS, SEALS)

        selected_destination = root / "Chọn từng tệp"
        selected = run_menu(cli, root, fd, selected_destination, ["2", "entry"], ["n", "p", "999", "1,2"])
        selected_root = session_path(selected_destination, selected)
        if "trang 2/" not in selected:
            raise RuntimeError(f"Pagination never advanced to page two:\n{selected}")
        if "Danh sách số không hợp lệ" not in selected:
            raise RuntimeError(f"Invalid file selection did not produce a retry diagnostic:\n{selected}")
        for number in (40, 41):
            require_contents(selected_root / "docs" / "records" / f"entry {number}.txt", b"abc", selected)
        if (selected_root / "docs" / "records" / "entry 42.txt").exists():
            raise RuntimeError(f"Recovery included an unselected entry:\n{selected}")

        single_destination = root / "Chọn một tệp"
        single = run_menu(cli, root, fd, single_destination, ["3", "BIN"], ["1"])
        single_root = session_path(single_destination, single)
        fragmented_bytes = b"A" * 4096 + b"B" * 4096 + b"C" * 8
        require_contents(single_root / "docs" / "records" / "fragmented.bin", fragmented_bytes, single)
        if (single_root / "docs" / "records" / "Résumé.txt").exists():
            raise RuntimeError(f"Extension filter returned a nonmatching file:\n{single}")

        destination = root / "Kết quả có dấu"
        transcript = run_menu(cli, root, fd, destination, ["1"], ["a"])
        recovered = session_path(destination, transcript)
        require_contents(recovered / "docs" / "records" / "Résumé.txt", b"abc", transcript)
        require_contents(recovered / "docs" / "records" / "fragmented.bin", fragmented_bytes, transcript)
        if (recovered / "docs" / "records" / "reallocated.bin").exists():
            raise RuntimeError(f"Recovery wrote a record flagged as reallocated:\n{transcript}")
        log = recovered / ".recovery-session.tsv"
        digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        if not log.is_file():
            raise RuntimeError(f"Session did not write a log:\n{transcript}")
        log_text = log.read_text(encoding="utf-8")
        if f"file\t26\textracted\t3\t{digest}\t" not in log_text:
            raise RuntimeError(f"Session log omitted the recovered file digest:\n{transcript}")
        if "summary\tfinished\t44\t0\t4\t0\n" not in log_text:
            raise RuntimeError(f"Session totals did not distinguish extracted and skipped files:\n{log_text}")
        if not all(label in transcript for label in ("Nguồn:", "Đích:", "Chế độ:", "Đang quét MFT", "Đủ byte: 44")):
            raise RuntimeError(f"Menu omitted source, destination, scan progress or totals:\n{transcript}")

        if hashlib.sha256(source.read_bytes()).digest() != original_digest:
            raise RuntimeError("Original RAW fixture was modified")
        if hashlib.sha256(os.pread(fd, len(source_bytes), 0)).digest() != original_digest:
            raise RuntimeError("Sealed RAW source data no longer matches the known SHA-256")


def main():
    if not hasattr(os, "memfd_create"):
        print("This kernel/Python combination cannot create a sealed memory-backed RAW fixture.")
        return 77
    try:
        fd = os.memfd_create("recovery-menu-raw-fixture", flags=os.MFD_ALLOW_SEALING)
    except OSError as exc:
        if exc.errno not in {errno.ENOSYS, errno.EACCES, errno.EPERM}:
            raise
        print(f"Cannot create the isolated memory-backed RAW fixture: {exc}")
        return 77
    try:
        exercise(*sys.argv[1:], fd)
    finally:
        os.close(fd)
    return 0


if __name__ == "__main__":
    sys.exit(main())

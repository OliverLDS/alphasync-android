#!/usr/bin/env python3
"""Sign and verify an AlphaSync install/update test pair on the signing Mac."""

import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import ssl
import subprocess
import sys
import tempfile
from zipfile import BadZipFile, ZipFile


KIT_NAME = "AlphaSync-release-test-kit"
KIT_FILES = {
    "install-unsigned.apk",
    "update-unsigned.apk",
    "apksigner.jar",
    "temurin-macos-x64.tar.gz",
}
OUTPUT_NAMES = {
    "install": "AlphaSync-install.apk",
    "update": "AlphaSync-update.apk",
}


def sha256_file(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def copy_kit(source, work, expected_manifest):
    if source.is_dir():
        for name in KIT_FILES | {"SHA256SUMS"}:
            shutil.copyfile(source / name, work / name)
    else:
        with ZipFile(source) as archive:
            for name in KIT_FILES | {"SHA256SUMS"}:
                with archive.open(f"{KIT_NAME}/{name}") as member, (work / name).open("wb") as target:
                    shutil.copyfileobj(member, target)

    manifest = work / "SHA256SUMS"
    if sha256_file(manifest) != expected_manifest:
        raise ValueError("The signing kit does not match the CI checksum.")
    checksums = dict(line.split()[::-1] for line in manifest.read_text().splitlines())
    if set(checksums) != KIT_FILES or any(sha256_file(work / name) != digest for name, digest in checksums.items()):
        raise ValueError("A signing kit file failed its checksum check.")


def find_download(folder, expected_manifest):
    for candidate in sorted(folder.glob(f"{KIT_NAME}*")):
        try:
            if candidate.is_dir():
                manifest = (candidate / "SHA256SUMS").read_bytes()
            elif candidate.suffix == ".zip":
                with ZipFile(candidate) as archive:
                    manifest = archive.read(f"{KIT_NAME}/SHA256SUMS")
            else:
                continue
        except (OSError, KeyError, BadZipFile):
            continue
        if hashlib.sha256(manifest).hexdigest() == expected_manifest:
            return candidate
    raise ValueError("Download the matching release test kit or pass its path as the second argument.")


def get_keychain_password():
    password = subprocess.run(
        ["/usr/bin/security", "find-generic-password", "-s", "AlphaSync Android release keystore",
         "-a", "com.alphasync.android", "-w"],
        capture_output=True,
    )
    if password.returncode != 0 or not password.stdout.strip():
        raise ValueError("The release password could not be read from Keychain. Run this from your Mac's Terminal.")
    return password.stdout.rstrip(b"\r\n") + b"\n"


def sign_pair(work, keys, output):
    runtime = work / "java"
    runtime.mkdir()
    subprocess.run(["/usr/bin/tar", "-xzf", str(work / "temurin-macos-x64.tar.gz"), "-C", str(runtime)], check=True)
    java = next(runtime.glob("*/Contents/Home/bin/java"), None)
    if java is None:
        raise ValueError("The portable Java runtime is missing its launcher.")

    cert = ssl.PEM_cert_to_DER_cert((keys / "alphasync-release-cert.pem").read_text())
    expected_cert = hashlib.sha256(cert).hexdigest()
    keystore = keys / "alphasync-release.p12"
    if not keystore.is_file():
        raise ValueError("The local release keystore is missing.")
    password = get_keychain_password()
    apksigner = [str(java), "-jar", str(work / "apksigner.jar")]

    for test_name, filename in OUTPUT_NAMES.items():
        signed_apk = work / filename
        subprocess.run(
            [*apksigner, "sign", "--ks", str(keystore), "--ks-type", "PKCS12",
             "--ks-key-alias", "alphasync-release", "--ks-pass", "stdin",
             "--out", str(signed_apk), str(work / f"{test_name}-unsigned.apk")],
            input=password, check=True,
        )
        verified = subprocess.run(
            [*apksigner, "verify", "--print-certs", str(signed_apk)],
            text=True, capture_output=True, check=True,
        )
        certs = re.findall(r"Signer #\d+ certificate SHA-256 digest:\s*([a-fA-F0-9]{64})", verified.stdout)
        if [value.lower() for value in certs] != [expected_cert]:
            raise ValueError(f"{filename} did not verify against the local AlphaSync release certificate.")

    output.mkdir(mode=0o700, parents=True, exist_ok=True)
    for filename in OUTPUT_NAMES.values():
        os.link(work / filename, output / filename)
        print(f"Verified {output / filename}")
    print(f"Release certificate SHA-256: {expected_cert}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest_sha256", help="SHA-256 of the kit manifest shown by GitHub Actions")
    parser.add_argument("kit", nargs="?", type=Path, help="Downloaded ZIP or extracted kit directory")
    parser.add_argument("--output-name", help="Subfolder in release-test-apks for this test pair")
    args = parser.parse_args()
    if not re.fullmatch(r"[a-fA-F0-9]{64}", args.manifest_sha256):
        parser.error("manifest_sha256 must be a 64-character SHA-256 digest")

    if args.output_name and not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*", args.output_name):
        parser.error("output-name must start with a letter or number and contain only letters, numbers, dots, underscores, and hyphens")

    os.umask(0o077)
    root = Path(__file__).resolve().parent
    keys = root / ".release-signing"
    output = root / "release-test-apks"
    if args.output_name:
        output /= args.output_name
    if output.is_symlink() or (root / "release-test-apks").is_symlink():
        sys.exit("The APK output folder must be a directory on this Mac.")
    if any((output / name).exists() or (output / name).is_symlink() for name in OUTPUT_NAMES.values()):
        sys.exit("A signed test APK already exists. Move the previous pair before signing a new one.")
    try:
        expected_manifest = args.manifest_sha256.lower()
        kit = args.kit.expanduser() if args.kit else find_download(Path.home() / "Downloads", expected_manifest)
        with tempfile.TemporaryDirectory(prefix="apk-signing-", dir=keys) as temp:
            work = Path(temp)
            copy_kit(kit, work, expected_manifest)
            sign_pair(work, keys, output)
    except (OSError, ValueError, KeyError, BadZipFile, subprocess.CalledProcessError) as error:
        sys.exit(f"Signing did not finish: {error}")


if __name__ == "__main__":
    main()

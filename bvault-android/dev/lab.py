"""The DJ laboratory, from the PC: the phone's only port holds the hub, so all of it goes over Wi-Fi.

    python dev/lab.py pair 192.168.1.20:37000 123456   # once: "Pair device with pairing code"
    python dev/lab.py connect 192.168.1.20:41000       # each time: the port on the Wireless debugging screen
    python dev/lab.py install                          # the debug APK just built
    python dev/lab.py follow                           # the laboratory's log, live, also saved
    python dev/lab.py snapshot                         # what Android says of USB, MIDI, audio and power
    python dev/lab.py pull                             # the laboratory's own files, in case Wi-Fi dropped

Everything is kept in dev/.local/lab (git-ignored). --serial picks a device when there are several.
"""

import argparse
import datetime
import pathlib
import subprocess
import sys

HERE = pathlib.Path(__file__).resolve().parent
OUT = HERE / ".local" / "lab"
APP = "com.beatvault.app.debug"
APK = HERE.parent / "app" / "build" / "outputs" / "apk" / "debug" / "app-debug.apk"
# Some answers are long; the first lines say what matters.
SNAPSHOT = [
    ("usb", ["dumpsys", "usb"]),
    ("midi", ["dumpsys", "midi"]),
    ("audio", ["dumpsys", "audio"]),
    ("audioflinger", ["dumpsys", "media.audio_flinger"]),
    ("battery", ["dumpsys", "battery"]),
    ("thermal", ["dumpsys", "thermalservice"]),
    ("usb-bus", ["ls", "-l", "/dev/bus/usb"]),
]


def adb(args, serial, **kw):
    cmd = ["adb"] + (["-s", serial] if serial else []) + args
    return subprocess.run(cmd, **kw)


def stamp():
    return datetime.datetime.now().strftime("%Y%m%d-%H%M%S")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial")
    sub = parser.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("pair")
    p.add_argument("address")
    p.add_argument("code")
    c = sub.add_parser("connect")
    c.add_argument("address")
    sub.add_parser("install")
    sub.add_parser("follow")
    sub.add_parser("snapshot")
    sub.add_parser("pull")
    args = parser.parse_args()
    OUT.mkdir(parents=True, exist_ok=True)

    if args.cmd == "pair":
        sys.exit(adb(["pair", args.address, args.code], None).returncode)
    if args.cmd == "connect":
        sys.exit(adb(["connect", args.address], None).returncode)
    if args.cmd == "install":
        sys.exit(adb(["install", "-r", str(APK)], args.serial).returncode)
    if args.cmd == "follow":
        path = OUT / f"logcat-{stamp()}.log"
        print(f"saving to {path}; Ctrl+C to stop", flush=True)
        # Only the laboratory, plus what Android says when USB comes and goes.
        filters = ["BVLab:I", "UsbHostManager:I", "UsbDeviceManager:I", "UsbAlsaManager:I", "MidiService:I", "*:S"]
        cmd = ["adb"] + (["-s", args.serial] if args.serial else []) + ["logcat", "-v", "time", "-T", "1"] + filters
        with open(path, "a", encoding="utf-8") as f, subprocess.Popen(
            cmd, stdout=subprocess.PIPE, text=True, encoding="utf-8", errors="replace"
        ) as proc:
            try:
                for line in proc.stdout:
                    f.write(line)
                    f.flush()
                    sys.stdout.write(line)
                    sys.stdout.flush()
            except KeyboardInterrupt:
                proc.terminate()
        return
    if args.cmd == "snapshot":
        path = OUT / f"snapshot-{stamp()}.txt"
        with open(path, "w", encoding="utf-8") as f:
            for name, cmd in SNAPSHOT:
                r = adb(["shell"] + cmd, args.serial, capture_output=True, text=True, encoding="utf-8", errors="replace")
                f.write(f"===== {name}: {' '.join(cmd)}\n{r.stdout}{r.stderr}\n")
        print(path)
        return
    if args.cmd == "pull":
        target = OUT / f"files-{stamp()}"
        sys.exit(adb(["pull", f"/sdcard/Android/data/{APP}/files/lab", str(target)], args.serial).returncode)


if __name__ == "__main__":
    main()

"""One-shot DeX task placement for a trusted, already connected development device."""

import argparse
import re
import subprocess
import time

PACKAGES = ("br.dev.estacao", "com.butterpollo.client")


def focused_task(dump, package):
    matches = []
    for block in re.split(r"(?m)^  Display: mDisplayId=", dump)[1:]:
        display = int(block.split()[0])
        if display <= 0 or not re.search(r"mCurrentFocus=Window\{[^\n]* u0 " + re.escape(package) + "/", block):
            continue
        size = re.search(r" cur=(\d+)x(\d+) ", block)
        if not size or int(size[1]) <= int(size[2]):
            continue
        for task in re.finditer(r"(?m)^ +\* Task\{\S+ #(\d+) type=standard A=\d+:" +
                                re.escape(package) + r" U=0 .*?visible=true visibleRequested=true .*?mode=(\w+)[^\n]*\n"
                                r"((?: +(?:\d+ LocalInsetsSources|InsetsSource [^\n]+)\n)*)"
                                r" +bounds=(\S+)", block):
            full = (task[2] == "fullscreen" and "type=captionBar" not in task[3]
                    and task[4] == f"[0,0][{size[1]},{size[2]}]")
            matches.append((display, int(task[1]), task[2], full))
    if len(matches) != 1:
        raise ValueError("Focus one matching window on a landscape external display.")
    return matches[0]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", help="Phone serial from adb devices")
    parser.add_argument("package", choices=PACKAGES)
    parser.add_argument("--apply", action="store_true", help="Move just the focused task to fullscreen")
    args = parser.parse_args()

    def shell(*command):
        return subprocess.check_output(["adb", "-s", args.serial, "shell", "dumpsys", *command],
                                       text=True, timeout=8)

    def current():
        return focused_task(shell("window", "displays"), args.package)

    target = current()
    display, task, mode, full = target
    print(f"Display {display}, task {task}, mode {mode}, borderless {full}")
    if full or not args.apply:
        return
    wm = ("activity", "service", "SystemUIService", "WMShell")
    if mode != "freeform" or "moveTaskOutOfDesk" not in shell(*wm, "help") or target != current():
        raise ValueError("Unsupported mode or changed focus. No task was moved.")
    shell(*wm, "desktopmode", "moveTaskOutOfDesk", str(task))
    for _ in range(8):
        time.sleep(.25)
        try:
            check = current()
        except ValueError:
            continue
        if check[:2] != target[:2]:
            break
        if check[3]:
            print("Verified fullscreen on the same display without a desktop caption.")
            return
    raise ValueError("Fullscreen unconfirmed. Check the DeX window menu.")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.SubprocessError) as error:
        raise SystemExit(str(error)) from error

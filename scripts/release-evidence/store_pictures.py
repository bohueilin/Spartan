#!/usr/bin/env python3
"""Take the Play listing's phone pictures from the real app, in sample mode, on an emulator.

    store_pictures.py --serial emulator-NNNN --avd NAME --apk QA.apk --out NEW_FOLDER store

Same options, checks and restore as emulator_acceptance.py, which it extends with one scenario. The
display is set to 1080x1920, so a capture is already 9:16 and is saved as it is, never retouched.
"""
import sys
import time

import emulator_acceptance as ea

DEMO = "am broadcast -a com.android.systemui.demo -e command "


@ea.scenario("store")
def sc_store(d, a):
    """Seven listing pictures and an optional eighth, in light theme at 9:30 in the morning."""
    d.airplane(True)
    d.fresh_install(a.apk)
    d.sh("wm size 1080x1920")
    d.sh("wm density 420")
    time.sleep(2)
    d.refresh_size()
    d.set_clock_utc(int(ea.next_local(d.epoch(), d.zone(), 9, 30).timestamp()))
    d.sh("settings put global sysui_demo_allowed 1")
    for command in ("enter", "clock -e hhmm 0930", "battery -e level 100 -e plugged false", "notifications -e visible false",
                    "network -e airplane hide -e wifi show -e level 4 -e fully true"):
        d.sh(DEMO + command)
    try:
        ea.onboard_sample(d)
        d.tab("Today")
        time.sleep(2)
        d.shot("1-today")
        d.tap("Why?", wait=2, text_only=True)  # not a step's sheet: its video card names another creator
        d.swipe_up(0.38)
        d.shot("3-why")
        d.to_top(2)
        d.tap("Hide", wait=2, text_only=True)
        for _ in range(2):
            d.swipe_up()
        time.sleep(1)
        d.shot("2-today-night")
        d.tap("Drink water and take it easy", wait=2, text_only=True)
        d.tap("Mark as done", wait=2, text_only=True)
        d.tab("Insights")
        time.sleep(1.5)
        d.shot("4-insights")
        d.tap("~Recovery 42%", wait=2)
        d.shot("5-reading")
        d.sh("input keyevent BACK")
        time.sleep(1.5)
        d.tab("Progress")
        time.sleep(1.5)
        d.shot("6-progress")
        d.tab("You")
        d.tap_node(d.scroll_to("WHOOP data", text_only=True), 2)
        d.shot("7-whoop-data")
        d.sh("input keyevent BACK")
        time.sleep(1.5)
        ea.open_privacy(d)
        time.sleep(1)
        d.shot("8-privacy")
    finally:
        d.sh(DEMO + "exit", check=False)
        d.sh("settings delete global sysui_demo_allowed", check=False)
    return {"result": "CAPTURED", "crashes": d.crashes()}


if __name__ == "__main__":
    sys.exit(ea.main())

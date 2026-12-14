def scroll_sheet(direction="up", times=1):
    """Scrolls the Studio sheet, without leaving the sheet."""
    for _ in range(times):
        x, y = sheet_anchor()
        dy = 420 if y > 1400 else 300
        if direction == "up":
            y2 = max(y - dy, 1120)
        else:
            y2 = min(y + dy, 2120)
        adb("shell input swipe %d %d %d %d 900" % (x, y, x, y2))
        rec_swipe(x, y, x, y2, 900)
        time.sleep(1.8)
        if len(REC["actions"]) > 0:
            REC["marks"].append((len(REC["actions"]) - 1, "swipe-%s" % direction))
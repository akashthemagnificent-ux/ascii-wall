adb logcat -c || true
# Start on Home, then force the dynamics handle area to open so Save preset is
# reachable for the run.
adb shell am start -W -n com.ash.asciiwall/.MainActivity
time.sleep 6
python3 - << 'PYBEGIN'
import xml.etree.ElementTree as ET, subprocess, time
r = ET.parse('/tmp/ui.xml').getroot()
on_home = any((n.get('text') or '') == 'Home' for n in r.iter('node'))
if not on_home:
    print('not-on-home; tapping Studio tab')
    subprocess.run('timeout 30 adb shell input tap 661 2221', shell=True)
    time.sleep(2)
PYBEGIN

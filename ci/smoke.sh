#!/bin/bash
# 在模擬器上實際跑一次：開 App、允許擷取、打開英文畫面、截圖
mkdir -p out; K=com.punong.gametranslator
shot(){ adb exec-out screencap -p > out/$1.png; }
tap(){ # 依文字點按鈕
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml out/u.xml >/dev/null 2>&1
  python3 - "$@" <<'P'
import re,sys,subprocess
s=open('out/u.xml',encoding='utf-8').read()
for w in sys.argv[1:]:
    m=re.search(r'text="'+re.escape(w)+r'"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s,re.I)
    if m:
        a,b,c,d=map(int,m.groups()); print('tap',w,(a+c)//2,(b+d)//2)
        subprocess.run(['adb','shell','input','tap',str((a+c)//2),str((b+d)//2)]); break
else: print('not found',sys.argv[1:],re.findall(r'text="([^"]+)"',s))
P
}
adb install -r GameTranslator.apk
adb shell appops set $K SYSTEM_ALERT_WINDOW allow
adb shell pm grant $K android.permission.POST_NOTIFICATIONS
adb logcat -c
adb shell am start -W -n $K/.MainActivity; sleep 6; shot 1-main
tap "開始翻譯"; sleep 4; shot 2-consent
tap "Start now" "Start recording" "Start" "Share screen" "Next"; sleep 4
adb root; sleep 4
adb shell am start -n $K/.DemoActivity; sleep 11; shot 3-demo
sleep 9; shot 4-next
for i in 1 2 3 4 5 6 7 8; do shot f$i; done
adb shell input tap 540 640; sleep 5; shot 5-pressed
adb shell pidof $K && echo alive || echo DEAD
adb shell dumpsys activity services $K | head -40 > out/service.txt
adb logcat -d > out/full.log; grep -n "GT  \|GT      :\|System.err\|FATAL\|AndroidRuntime\|gametranslator" out/full.log | tail -150 > out/log.txt; rm out/full.log

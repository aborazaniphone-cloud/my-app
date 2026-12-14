#!/usr/bin/env python3
"""Made-up settings for the emulator pictures (see run.sh): writes the app's settings files into a folder.
Nothing here is a real store's data — the names, numbers and amounts are invented.

  seed.py <out dir> <the emulator clock's hours from UTC> [license|full|coupons]
"""
import json, os, sys, time
from xml.sax.saxutils import escape

out, off = sys.argv[1], int(sys.argv[2])
what = sys.argv[3] if len(sys.argv) > 3 else 'full'
os.makedirs(out, exist_ok=True)

MIN, HOUR, DAY = 60_000, 3_600_000, 86_400_000
now = int(time.time() * 1000)
day0 = (now + off * HOUR) // DAY * DAY - off * HOUR  # today's midnight on the emulator


class Long(int):
    pass


def write(name, items):
    s = ["<?xml version='1.0' encoding='utf-8' standalone='yes' ?>", '<map>']
    for k, v in items.items():
        if isinstance(v, bool):
            s.append('    <boolean name="%s" value="%s" />' % (k, 'true' if v else 'false'))
        elif isinstance(v, Long):
            s.append('    <long name="%s" value="%d" />' % (k, v))
        elif isinstance(v, int):
            s.append('    <int name="%s" value="%d" />' % (k, v))
        else:
            s.append('    <string name="%s">%s</string>' % (k, escape(v)))
    s.append('</map>')
    with open(os.path.join(out, name + '.xml'), 'w', encoding='utf-8') as f:
        f.write('\n'.join(s) + '\n')


if what == 'coupons':
    # 🎁 sixty-three made-up coupons as the coupons page would be read (the app keeps them in files/coupons.json)
    states = ['مفعل', 'مفعل', 'معطل', 'منتهي الصلاحية', 'مفعل', 'مكتمل الاستخدام', 'مجدول']
    names = ['RAMADAN', 'WELCOME', 'VIP', 'EID', 'SUMMER', 'FRIENDS', 'NEW', 'GIFT', 'OUD']
    rows = [{'id': str(1900000000 + i * 7919), 'c': '%s%d' % (names[i % len(names)], 5 + i), 'd': '' if i % 4 else 'عرض خاص',
             'a': str(50 + i) if i % 3 == 0 else '%d%%' % (5 + i % 20), 's': '2026-12-01' if i % 5 == 0 else '-',
             'e': '2026-12-31' if i % 6 == 0 else 'بدون تاريخ انتهاء', 'st': states[i % len(states)]} for i in range(63)]
    with open(os.path.join(out, 'coupons.json'), 'w', encoding='utf-8') as f:
        json.dump({'at': now, 'rows': rows, 'complete': True, 'total': 63, 'store': ''}, f, ensure_ascii=False)
    sys.exit(0)

# the device is «مالك», checked a moment ago (so the app opens without the list on the internet)
write('license', {'state': 'ok', 'checkedAt': Long(now), 'serverAt': Long(now), 'savedAt': Long(now),
                  'until': Long(0), 'owner': True, 'name': 'CI'})
if what == 'license':
    sys.exit(0)

NAMES = ['فهد العتيبي', 'خالد المنصوري', 'نورة السبيعي', 'سارة القحطاني', 'عبدالله الشهري', 'ريم الدوسري', 'ماجد الحربي',
         'هند الزهراني', 'سلطان المطيري', 'منى الغامدي', 'تركي العنزي', 'لطيفة البقمي']
AMOUNTS = [650, 1150, 420, 380, 900, 560, 720, 1340, 480, 610, 830, 410]  # 8,450 in all
ev, no = [], 304871200


def order(t, i, pay='paid', intl=False, label=True):
    global no
    no += 7
    ev.append({'k': 'new', 'no': str(no), 'name': NAMES[i % len(NAMES)], 'pay': pay, 'amt': AMOUNTS[i % len(AMOUNTS)],
               'intl': intl, 't': t})
    if label:
        ev.append({'k': 'intl', 'no': str(no), 'courier': 'DHL', 't': t + 50_000} if intl
                  else {'k': 'label', 'no': str(no), 't': t + 40_000})


# the six days before today: 5, 8, 4, 10, 7, 9 orders
for back, n in zip(range(6, 0, -1), [5, 8, 4, 10, 7, 9]):
    for i in range(n):
        order(day0 - back * DAY + 10 * HOUR + i * (11 * HOUR // n), i + back, pay=['paid', 'unpaid', 'cod'][i % 3])

# today: 12 orders (9 labels, one of them abroad), one that stopped; the last three are the newest on screen
span = max(now - day0 - 50 * MIN, 12 * MIN)
for i in range(9):
    order(day0 + (i + 1) * span // 10, i + 3, pay=['paid', 'unpaid', 'cod'][i % 3], label=i < 6)
ev.append({'k': 'stop', 'name': NAMES[2], 'why': 'العنوان المختصر ناقص', 't': now - 41 * MIN})
order(now - 33 * MIN, 2, label=True)
order(now - 18 * MIN, 1, intl=True)
order(now - 4 * MIN, 0)
ev.sort(key=lambda e: e['t'])
write('report', {'ev': json.dumps(ev, ensure_ascii=False)})

# 📋 المتابعة: six orders waiting for payment, read twenty minutes ago
rows = [{'no': str(304870100 + i * 13), 'name': NAMES[(i + 5) % len(NAMES)], 'amount': str(AMOUNTS[(i + 4) % len(AMOUNTS)]),
         'age': i % 3, 'ago': 'منذ %d ساعة' % (i + 2)} for i in range(6)]
write('follow', {'list_pay': json.dumps({'count': 6, 'rows': rows}, ensure_ascii=False), 'at_pay': Long(now - 20 * MIN)})

# إعدادات متجري filled
write('salla', {'storeV1': True, 'storeDone': True, 'pName': 'دهن عود', 'floatOn': True, 'noDup': False})

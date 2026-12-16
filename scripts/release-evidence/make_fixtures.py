#!/usr/bin/env python3
"""Write synthetic device-acceptance fixtures for Spartan (stdlib only; run with python3 -I).

    python3 -I scripts/release-evidence/make_fixtures.py OUT [--today YYYY-MM-DD]

OUT must be a new or empty folder outside any git work tree. It receives:
  whoop-A/  21 days of WHOOP-format CSVs ending today (cycles, sleeps, workouts, journal)
  whoop-S/  the same 21-day shape ending three days ago, for the stale-input checks
  bad.csv   a CSV with an unknown header, for the import-error check
  photo.png a generated 512x512 picture (no person, no metadata) for the private-photo check
  FIXTURES.txt  what each file is for, with SHA-256 hashes
Every value is synthetic and generated from a fixed seed per end date. Headers match the WHOOP export
format that WhoopCsvParserTest covers. Timestamps are local and never later than now.
"""
import argparse
import csv
import datetime
import hashlib
import os
import random
import struct
import sys
import zlib

CYCLES = ('Cycle start time,Cycle end time,Cycle timezone,Recovery score %,Resting heart rate (bpm),'
          'Heart rate variability (ms),Skin temp (celsius),Blood oxygen %,Day Strain,Energy burned (cal),'
          'Max HR (bpm),Average HR (bpm),Sleep onset,Wake onset,Sleep performance %,Respiratory rate (rpm),'
          'Asleep duration (min),In bed duration (min),Light sleep duration (min),Deep (SWS) duration (min),'
          'REM duration (min),Awake duration (min),Sleep need (min),Sleep debt (min),Sleep efficiency %,'
          'Sleep consistency %').split(',')
SLEEPS = ('Cycle start time,Cycle end time,Cycle timezone,Sleep onset,Wake onset,Sleep performance %,'
          'Respiratory rate (rpm),Asleep duration (min),In bed duration (min),Light sleep duration (min),'
          'Deep (SWS) duration (min),REM duration (min),Awake duration (min),Sleep need (min),'
          'Sleep debt (min),Sleep efficiency %,Sleep consistency %,Nap').split(',')
WORKOUTS = ('Cycle start time,Cycle end time,Cycle timezone,Workout start time,Workout end time,Duration (min),'
            'Activity name,Activity Strain,Energy burned (cal),Max HR (bpm),Average HR (bpm),HR Zone 1 %,'
            'HR Zone 2 %,HR Zone 3 %,HR Zone 4 %,HR Zone 5 %,GPS enabled').split(',')
JOURNAL = 'Cycle start time,Cycle end time,Cycle timezone,Question text,Answered yes,Notes'.split(',')
ACTIVITIES = ('Walking', 'Running', 'Cycling', 'Yoga', 'Functional Fitness')
QUESTIONS = ('Read before bed?', 'Stretched today?', 'Spent time outdoors?')
DAYS = 21


def stamp(moment):
    return moment.strftime('%Y-%m-%d %H:%M:%S')


def write_csv(path, header, rows):
    with open(path, 'w', newline='', encoding='utf-8') as out:
        writer = csv.writer(out, lineterminator='\n')
        writer.writerow(header)
        writer.writerows(rows)


def whoop_set(folder, last_day, now, zone):
    """Writes one export ending on last_day; returns the row counts."""
    rng = random.Random('spartan-fixture-%s' % last_day.isoformat())
    os.makedirs(folder)
    nights = []
    for offset in range(DAYS, -1, -1):  # one extra night so the first day has a cycle start
        day = last_day - datetime.timedelta(days=offset)
        onset = datetime.datetime.combine(day, datetime.time(22, 15)) - datetime.timedelta(days=1)
        onset += datetime.timedelta(minutes=rng.randint(0, 150))
        asleep = rng.randint(330, 480)
        awake = rng.randint(20, 55)
        wake = onset + datetime.timedelta(minutes=asleep + awake)
        latest = now - datetime.timedelta(minutes=5)
        if wake > latest:  # tonight's data cannot be in the future: move the whole night back
            wake, onset = latest, latest - datetime.timedelta(minutes=asleep + awake)
        nights.append((day, onset, wake, asleep, awake))
    nights = nights[1:]
    cycles, sleeps, workouts, journal = [], [], [], []
    for index, (day, onset, wake, asleep, awake) in enumerate(nights):
        end = stamp(nights[index + 1][1]) if index + 1 < len(nights) else ''
        light, deep = asleep // 2, asleep // 5
        rem = asleep - light - deep
        need = rng.randint(480, 540)
        sleep = [rng.randint(60, 98), '%.1f' % rng.uniform(13.8, 15.8), asleep, asleep + awake, light, deep, rem,
                 awake, need, max(0, need - asleep - rng.randint(0, 60)), round(100.0 * asleep / (asleep + awake)),
                 rng.randint(60, 92)]
        oxygen = '' if index % 9 == 4 else '%.2f' % rng.uniform(94.5, 98.5)
        cycles.append([stamp(onset), end, zone, rng.randint(34, 92), rng.randint(52, 64), rng.randint(40, 95),
                       '%.2f' % rng.uniform(33.0, 34.2), oxygen, '%.1f' % rng.uniform(5.0, 16.5),
                       rng.randint(1700, 2700), rng.randint(140, 185), rng.randint(58, 82),
                       stamp(onset), stamp(wake)] + sleep)
        sleeps.append([stamp(onset), end, zone, stamp(onset), stamp(wake)] + sleep + ['false'])
        start = datetime.datetime.combine(day, datetime.time(17, 30)) + datetime.timedelta(minutes=rng.randint(0, 90))
        minutes = rng.randint(25, 70)
        if index % 2 == 0 and start + datetime.timedelta(minutes=minutes) <= now:
            zones = [rng.randint(10, 30) for _ in range(4)]
            zones.append(max(0, 100 - sum(zones)))
            workouts.append([stamp(onset), end, zone, stamp(start), stamp(start + datetime.timedelta(minutes=minutes)),
                             minutes, ACTIVITIES[index % len(ACTIVITIES)], '%.1f' % rng.uniform(4.0, 14.0),
                             rng.randint(150, 650), rng.randint(130, 182), rng.randint(105, 150)] + zones +
                            ['true' if index % 4 == 0 else 'false'])
        if index % 5 == 2:
            nap_start = datetime.datetime.combine(day, datetime.time(13, 30))
            if nap_start + datetime.timedelta(minutes=40) <= now:
                sleeps.append([stamp(onset), end, zone, stamp(nap_start), stamp(nap_start + datetime.timedelta(minutes=40)),
                               '', '', 32, 40, 20, 6, 6, 8, '', '', 80, '', 'true'])
        journal.append([stamp(onset), end, zone, QUESTIONS[index % len(QUESTIONS)],
                        'true' if rng.random() < 0.6 else 'false', ''])
    write_csv(os.path.join(folder, 'physiological_cycles.csv'), CYCLES, cycles)
    write_csv(os.path.join(folder, 'sleeps.csv'), SLEEPS, sleeps)
    write_csv(os.path.join(folder, 'workouts.csv'), WORKOUTS, workouts)
    write_csv(os.path.join(folder, 'journal_entries.csv'), JOURNAL, journal)
    return {'cycles': len(cycles), 'sleeps': len(sleeps), 'workouts': len(workouts), 'journal': len(journal)}


def png(path, size=512):
    """A soft generated gradient with a ring, written with zlib and struct only."""
    rows = []
    for y in range(size):
        row = bytearray([0])  # filter: none
        for x in range(size):
            ring = abs(((x - size / 2) ** 2 + (y - size / 2) ** 2) ** 0.5 - size / 3) < 12
            row += bytes((250, 196, 120) if ring else (40 + x * 150 // size, 70 + y * 100 // size, 140))
        rows.append(bytes(row))

    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data) & 0xFFFFFFFF)
    with open(path, 'wb') as out:
        out.write(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', size, size, 8, 2, 0, 0, 0)) +
                  chunk(b'IDAT', zlib.compress(b''.join(rows), 9)) + chunk(b'IEND', b''))


def inside_git_work_tree(path):
    folder = path
    while True:
        if os.path.exists(os.path.join(folder, '.git')):
            return True
        parent = os.path.dirname(folder)
        if parent == folder:
            return False
        folder = parent


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('out')
    parser.add_argument('--today', help='local date the A set ends on, not in the future (default: today)')
    args = parser.parse_args()
    out = os.path.abspath(args.out)
    if os.path.exists(out) and os.listdir(out):
        sys.exit('make_fixtures: %s must be a new or empty folder' % args.out)
    if inside_git_work_tree(out):
        sys.exit('make_fixtures: write fixtures outside any git work tree')
    now = datetime.datetime.now().replace(microsecond=0)
    today = datetime.date.fromisoformat(args.today) if args.today else now.date()
    if today > now.date():
        sys.exit('make_fixtures: --today must not be in the future')
    if today != now.date():
        now = datetime.datetime.combine(today, datetime.time(23, 59))
    offset = now.astimezone().utcoffset() or datetime.timedelta(0)
    sign = '-' if offset < datetime.timedelta(0) else '+'
    minutes = abs(int(offset.total_seconds())) // 60
    zone = 'UTC%s%02d:%02d' % (sign, minutes // 60, minutes % 60)
    os.makedirs(out, exist_ok=True)
    counts = {
        'whoop-A': whoop_set(os.path.join(out, 'whoop-A'), today, now, zone),
        'whoop-S': whoop_set(os.path.join(out, 'whoop-S'), today - datetime.timedelta(days=3), now, zone),
    }
    write_csv(os.path.join(out, 'bad.csv'), ['Date', 'Steps', 'Calories'],
              [[(today - datetime.timedelta(days=d)).isoformat(), 8000 + 150 * d, 2000 + 10 * d] for d in range(3)])
    png(os.path.join(out, 'photo.png'))

    lines = ['Spartan synthetic device-acceptance fixtures (not real health data).',
             'Generated %s; set A ends %s, set S ends %s; timezone label %s.' % (
                 stamp(datetime.datetime.now()), today, today - datetime.timedelta(days=3), zone),
             'whoop-A: import all four CSVs: fresh 21-day history. %s' % counts['whoop-A'],
             'whoop-S: import all four CSVs: the latest reading is three days old. %s' % counts['whoop-S'],
             'bad.csv: unknown header; the import must reject it without changing stored data.',
             'photo.png: generated picture for the private profile photo check.', '', 'SHA-256:']
    for folder, _, files in sorted(os.walk(out)):
        for name in sorted(files):
            path = os.path.join(folder, name)
            lines.append('%s  %s' % (hashlib.sha256(open(path, 'rb').read()).hexdigest(), os.path.relpath(path, out)))
    with open(os.path.join(out, 'FIXTURES.txt'), 'w', encoding='utf-8') as summary:
        summary.write('\n'.join(lines) + '\n')
    print('\n'.join(lines))
    return 0


if __name__ == '__main__':
    sys.exit(main())

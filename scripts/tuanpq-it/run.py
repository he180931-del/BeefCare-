#!/usr/bin/env python3
"""TuanPQ – Report 5.2 integration run for FE-08..FE-12 (temporary, CI only).

Entry points used: the real Vite frontend (http://127.0.0.1:5173, proxy /api) driven by Playwright, and the
real Spring Boot API on PostgreSQL 16.15 for fixtures and read-back. Every case writes one screenshot
`<CASE>-R1.png`, and `results.json` gets status, observations and API read-back. No secret is written.
"""
import argparse
import json
import os
import sys
import traceback
from datetime import datetime

sys.path.insert(0, os.path.dirname(__file__))
from itlib import Api, Ui, Fixture  # noqa: E402
import cases  # noqa: E402


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--out', default='evidence')
    ap.add_argument('--only', default='')
    ap.add_argument('--explore', action='store_true')
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)
    password = os.environ['BEEFCARE_DEV_PASSWORD']
    fx = Fixture(password)
    fx.seed()
    with open(os.path.join(args.out, 'fixture.json'), 'w') as fh:
        json.dump(fx.summary(), fh, ensure_ascii=False, indent=1)
    results = {}
    with Ui(args.out) as ui:
        if args.explore:
            cases.explore(ui, fx, args.out)
        selected = [c for c in cases.CASES if not args.only or c.id.startswith(tuple(args.only.split(',')))]
        for case in selected:
            started = datetime.now().astimezone().isoformat(timespec='seconds')
            ctx = cases.Ctx(ui, fx, case.id, args.out)
            try:
                case.fn(ctx)
                status = 'Passed' if not ctx.failures else 'Failed'
            except Exception as exc:  # the case could not finish: keep the trace for triage
                ctx.note('EXCEPTION ' + type(exc).__name__ + ': ' + str(exc)[:400])
                ctx.trace = traceback.format_exc()[-1500:]
                status = 'Failed'
            ctx.shot_if_missing()
            results[case.id] = {'status': status, 'started': started, 'observed': ctx.observed,
                                'failures': ctx.failures, 'trace': getattr(ctx, 'trace', ''), 'shots': ctx.shots}
            print(f'{case.id}: {status} {"; ".join(ctx.failures)[:300]}', flush=True)
            ui.reset()
    with open(os.path.join(args.out, 'results.json'), 'w') as fh:
        json.dump(results, fh, ensure_ascii=False, indent=1)
    counts = {}
    for r in results.values():
        counts[r['status']] = counts.get(r['status'], 0) + 1
    print('SUMMARY', json.dumps(counts))


if __name__ == '__main__':
    main()

"""FE-08..FE-12 integration cases (TuanPQ). Each case drives the real UI and reads back through the real API."""
import json
import os
from itlib import WEB


class Ctx:
    def __init__(self, ui, fx, case_id, out):
        self.ui, self.fx, self.id, self.out = ui, fx, case_id, out
        self.observed, self.failures, self.shots = [], [], []

    def note(self, text):
        self.observed.append(text)

    def check(self, ok, text):
        (self.observed if ok else self.failures).append(('OK ' if ok else 'FAIL ') + text)
        return ok

    def shot(self, label=''):
        name = f'{self.id}-R1{("-" + label) if label else ""}.png'
        self.ui.page.screenshot(path=os.path.join(self.out, name), full_page=False)
        self.shots.append(name)

    def shot_if_missing(self):
        if not self.shots and getattr(self.ui, 'ctx', None):
            try:
                self.shot()
            except Exception:
                pass


def explore(ui, fx, out):
    """One-off: screenshots + ARIA snapshots of the FE-08..FE-12 screens with the seeded data."""
    os.makedirs(os.path.join(out, 'explore'), exist_ok=True)
    page = ui.login('MANAGER', fx.password)

    def dump(name):
        page.wait_for_timeout(1200)
        page.screenshot(path=os.path.join(out, 'explore', name + '.png'), full_page=True)
        with open(os.path.join(out, 'explore', name + '.txt'), 'w') as fh:
            try:
                fh.write(page.locator('body').aria_snapshot())
            except Exception as exc:
                fh.write('aria failed ' + str(exc))

    dump('00-after-farm-select')
    st = fx.c('ST1')['code']
    cw = fx.c('CW1')['code']
    for path, name in [(f'/cattle/{st}', '01-profile-steer'), (f'/cattle/{cw}', '02-profile-cow'), ('/can-nang', '03-growth'),
                       ('/tiem-phong', '04-vacc'), ('/suc-khoe', '05-health'), ('/sinh-san', '06-repro'), (f'/cattle/{cw}/sinh-san/de', '07-calving')]:
        try:
            page.goto(WEB + path)
            page.wait_for_load_state('networkidle')
            dump(name)
        except Exception as exc:
            print('explore', path, exc)
    for tab in ['Tăng trưởng', 'Tiêm phòng', 'Sức khỏe', 'Sinh sản']:
        for code, who in [(st, 'steer'), (cw, 'cow')]:
            try:
                page.goto(WEB + f'/cattle/{code}')
                page.wait_for_load_state('networkidle')
                page.get_by_role('tab', name=tab).first.click()
                page.wait_for_load_state('networkidle')
                dump(f'10-tab-{tab[:6]}-{who}')
            except Exception as exc:
                print('tab', tab, who, exc)
    for sub in ['/tiem-phong/lich', '/tiem-phong/ghi-nhan', '/tiem-phong/lich-su', '/suc-khoe/ca-benh']:
        try:
            page.goto(WEB + sub); page.wait_for_load_state('networkidle'); dump('20' + sub.replace('/', '_'))
        except Exception as exc:
            print('sub', sub, exc)


CASES = []

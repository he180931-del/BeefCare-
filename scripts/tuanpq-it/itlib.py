"""Helpers for the TuanPQ integration run: real API client, fixture seeding and the Playwright session."""
import http.cookiejar
import json
import re
import urllib.error
import urllib.request
import uuid
from datetime import date, timedelta

BASE = 'http://127.0.0.1:8080'
WEB = 'http://127.0.0.1:5173'
FARM_A = 'BeefCare Local Farm A'
FARM_B = 'BeefCare Local Farm B'
USERS = {'OWNER': 'owner@beefcare.local', 'MANAGER': 'manager@beefcare.local', 'TECHNICIAN': 'technician@beefcare.local',
         'OTHER_OWNER': 'other-owner@beefcare.local'}
RUN = uuid.uuid4().hex[:6]


class ApiError(Exception):
    def __init__(self, path, status, body):
        super().__init__(f'{path}: HTTP {status} {body.get("code") if isinstance(body, dict) else ""}')
        self.status, self.body = status, body

    @property
    def code(self):
        b = self.body if isinstance(self.body, dict) else {}
        return b.get('code') or b.get('messageCode') or b.get('title')


class Api:
    """Cookie + CSRF session against the real backend."""

    def __init__(self, email, password):
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))
        self.csrf = None
        self.log = []
        self._csrf()
        self.call('POST', '/api/authenticate', {'username': email, 'password': password, 'rememberMe': False})
        self._csrf()

    def _csrf(self):
        self.csrf = self.call('GET', '/api/csrf')['token']

    def call(self, method, path, data=None, key=None, quiet=False):
        headers = {'Accept': 'application/json'}
        payload = None
        if data is not None:
            payload = json.dumps(data, ensure_ascii=False).encode()
            headers['Content-Type'] = 'application/json'
        if method != 'GET':
            headers['X-XSRF-TOKEN'] = self.csrf or ''
            headers['Idempotency-Key'] = key or str(uuid.uuid4())
        req = urllib.request.Request(BASE + path, data=payload, headers=headers, method=method)
        try:
            with self.opener.open(req, timeout=30) as resp:
                raw = resp.read()
                body = json.loads(raw) if raw else None
                status = resp.status
        except urllib.error.HTTPError as exc:
            raw = exc.read()
            try:
                body = json.loads(raw) if raw else None
            except ValueError:
                body = {'raw': raw[:300].decode(errors='replace')}
            status = exc.code
        if not quiet and path not in ('/api/csrf', '/api/authenticate'):
            self.log.append({'method': method, 'path': path, 'status': status,
                             'code': (body or {}).get('code') if isinstance(body, dict) else None})
        if status >= 400:
            raise ApiError(path, status, body)
        return body


def rows(payload, *keys):
    if isinstance(payload, list):
        return payload
    for k in keys + ('items', 'content', 'rows'):
        v = payload.get(k) if isinstance(payload, dict) else None
        if isinstance(v, list):
            return v
    return []


class Fixture:
    """Farm A data for FE-08..FE-12, created only through the API (entry voucher, catalogue)."""

    def __init__(self, password):
        self.password = password
        self.api = {r: Api(e, password) for r, e in USERS.items()}
        self.owner = self.api['OWNER']
        farms = [f for f in self.owner.call('GET', '/api/farms') if f['name'] == FARM_A]
        self.farm = farms[0]['id']
        other = [f for f in self.api['OTHER_OWNER'].call('GET', '/api/farms') if f['name'] == FARM_B]
        self.farm_b = other[0]['id'] if other else None
        self.root = f'/api/farms/{self.farm}'
        self.cattle = {}
        self.today = date.today()

    def summary(self):
        return {'farmA': self.farm, 'farmB': self.farm_b, 'today': self.today.isoformat(), 'run': RUN,
                'cattle': {k: {'id': v['id'], 'code': v['code'], 'tag': v['tag']} for k, v in self.cattle.items()},
                'medicine': getattr(self, 'medicine', None), 'vx14': getattr(self, 'vx14', None), 'vaccines': getattr(self, 'vaccines', None)}

    def seed(self):
        o = self.owner
        cat = o.call('GET', self.root + '/catalogues')
        self.catalogues = cat
        breed = next(b for b in cat['breeds'] if b['code'] == 'LAISIND')
        purposes = {p['type']: p for p in cat['productionPurposes'] if p.get('available')}
        pen_f = o.call('POST', self.root + '/pens', {'code': 'IT-VB', 'name': 'IT vỗ béo', 'capacity': 30, 'description': 'TuanPQ IT',
                                                  'initialStatus': 'ACTIVE', 'criteria': {'purposeTypes': [], 'lifeStages': []}}, 'it-pen-vb-' + RUN)
        pen_b = o.call('POST', self.root + '/pens', {'code': 'IT-SS', 'name': 'IT sinh sản', 'capacity': 30, 'description': 'TuanPQ IT',
                                                  'initialStatus': 'ACTIVE', 'criteria': {'purposeTypes': [], 'lifeStages': []}}, 'it-pen-ss-' + RUN)
        self.pen_f, self.pen_b = pen_f, pen_b
        herd = [
            # key, tag, sex, stage, purpose, kg, pen
            ('ST1', 'IT-ST1', 'MALE', 'YOUNG_STOCK', 'FATTENING', 320, pen_f),
            ('ST2', 'IT-ST2', 'MALE', 'YOUNG_STOCK', 'FATTENING', 305, pen_f),
            ('ST3', 'IT-ST3', 'MALE', 'YOUNG_STOCK', 'FATTENING', 300, pen_f),
            ('ST4', 'IT-ST4', 'MALE', 'YOUNG_STOCK', 'FATTENING', 310, pen_f),
            ('ST5', 'IT-ST5', 'MALE', 'YOUNG_STOCK', 'FATTENING', 315, pen_f),
            ('CW1', 'IT-CW1', 'FEMALE', 'ADULT', 'BREEDING', 360, pen_b),
            ('CW2', 'IT-CW2', 'FEMALE', 'ADULT', 'BREEDING', 350, pen_b),
            ('CW3', 'IT-CW3', 'FEMALE', 'ADULT', 'BREEDING', 355, pen_b),
            ('CW4', 'IT-CW4', 'FEMALE', 'ADULT', 'BREEDING', 345, pen_b),
            ('CW5', 'IT-CW5', 'FEMALE', 'ADULT', 'BREEDING', 365, pen_b),
        ]
        lines = [{'earTagNumber': t, 'breedId': breed['id'], 'sex': sex, 'ageMonths': 30 if stage == 'ADULT' else 18,
                  'lifeStage': stage, 'purposeId': purposes[pur]['id'], 'entryWeightKg': kg, 'weightBasis': 'MEASURED',
                  'penId': pen['id'], 'unitPrice': 80000} for _, t, sex, stage, pur, kg, pen in herd]
        entry_date = max(pen_f['statusEffectiveDate'], pen_b['statusEffectiveDate'])
        v = o.call('POST', self.root + '/entry-vouchers', {
            'entryType': 'PURCHASE', 'entryDate': entry_date, 'newSeller': {'name': 'Người bán IT'},
            'quarantineCertNo': 'IT-2026', 'note': 'TuanPQ integration fixture', 'pricingBasis': 'PER_KG',
            'transportFee': 0, 'amountPaid': 0, 'paymentDueDate': (self.today + timedelta(days=30)).isoformat(), 'lines': lines,
        }, 'it-voucher-' + RUN)
        posted = o.call('POST', self.root + f'/entry-vouchers/{v["id"]}/post', {'expectedVersion': v['version'], 'printQr': False}, 'it-post-' + RUN)
        herd_rows = rows(o.call('GET', self.root + '/cattle?size=100'), 'items', 'content')
        by_tag = {r.get('earTagNumber') or r.get('earTag'): r for r in herd_rows}
        for key, tag, *_ in herd:
            r = by_tag.get(tag)
            if r is None:
                raise RuntimeError(f'cattle {tag} not found after posting voucher {posted.get("cattleCodes")}')
            self.cattle[key] = {'id': r['id'], 'code': r.get('displayCode'), 'tag': tag}
        med = o.call('POST', self.root + '/medicines', {'code': 'IT-PS', 'name': 'Penicillin - Streptomycin',
                                                       'description': 'TuanPQ IT', 'dose': '20 ml', 'route': 'INTRAMUSCULAR',
                                                       'withdrawalDays': 30, 'available': True}, 'it-med-' + RUN)
        self.medicine = {'id': med['id'], 'name': med['name']}
        vx = o.call('POST', self.root + '/vaccines', {'code': 'IT-VX14', 'name': 'Vắc-xin Tụ huyết trùng IT', 'diseasePrevented': 'Tụ huyết trùng',
                                                     'manufacturer': 'IT', 'dose': '2 ml', 'route': 'SC', 'withdrawalDays': 14,
                                                     'boosterInterval': None, 'available': True}, 'it-vx14-' + RUN)
        self.vx14 = {'id': vx['id'], 'name': vx['name']}
        self.vaccines = {v['code']: {'id': v['id'], 'name': v['name']} for v in rows(o.call('GET', self.root + '/vaccines'), 'items')}

    def c(self, key):
        return self.cattle[key]


class Ui:
    """One Chromium; a fresh context per case and role (cookie session via the real /api/authenticate)."""

    def __init__(self, out):
        self.out = out

    def __enter__(self):
        from playwright.sync_api import sync_playwright
        self.pw = sync_playwright().start()
        self.browser = self.pw.chromium.launch()
        self.ctx = None
        return self

    def __exit__(self, *exc):
        self.reset()
        self.browser.close()
        self.pw.stop()

    def reset(self):
        if self.ctx:
            self.ctx.close()
        self.ctx = None

    def login(self, role, password, farm_name=FARM_A):
        self.reset()
        self.ctx = self.browser.new_context(viewport={'width': 1440, 'height': 900}, locale='vi-VN', timezone_id='Asia/Ho_Chi_Minh')
        self.ctx.set_default_timeout(15000)
        page = self.ctx.new_page()
        token = self.ctx.request.get(WEB + '/api/csrf').json()['token']
        r = self.ctx.request.post(WEB + '/api/authenticate', headers={'X-XSRF-TOKEN': token},
                                  data={'username': USERS[role], 'password': password, 'rememberMe': False})
        if r.status >= 400:
            raise RuntimeError(f'login {role}: HTTP {r.status}')
        self.net = []
        page.on('response', self._on_response)
        page.goto(WEB + '/chon-trai')
        page.wait_for_load_state('networkidle')
        if farm_name:
            card = page.get_by_role('heading', name=farm_name).locator('xpath=ancestor::*[.//button[normalize-space()="Vào trại"]][1]')
            card.get_by_role('button', name='Vào trại').first.click()
            page.wait_for_url(lambda url: '/chon-trai' not in url, timeout=15000)
            page.wait_for_load_state('networkidle')
        self.page = page
        return page

    def _on_response(self, resp):
        url = resp.url
        if '/api/' not in url or resp.request.method == 'GET':
            return
        entry = {'method': resp.request.method, 'path': url.split('5173', 1)[-1], 'status': resp.status, 'code': None}
        if resp.status >= 400:
            try:
                body = resp.json()
                entry['code'] = body.get('code') or body.get('messageCode') or body.get('title')
            except Exception:
                pass
        self.net.append(entry)


def slug(text):
    return re.sub(r'[^a-z0-9]+', '-', text.lower()).strip('-')[:40]

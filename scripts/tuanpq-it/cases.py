"""FE-08..FE-12 integration cases (TuanPQ). Each case drives the real UI (Vite + Spring Boot + PostgreSQL) and
reads the result back through the real API. Case ids match the Report 5.2 workbook."""
import os
import re
from datetime import datetime, timedelta, timezone

from itlib import WEB, ApiError

VN = timezone(timedelta(hours=7))


class Case:
    def __init__(self, cid, title, fn):
        self.id, self.title, self.fn = cid, title, fn


CASES = []


def case(cid, title):
    def deco(fn):
        CASES.append(Case(cid, title, fn))
        return fn
    return deco


def now_vn():
    return datetime.now(VN)


STATE = {}


def shown(iso_local):
    """'2026-12-09T11:08' -> '09/12/2026 11:08' (format used by the UI)."""
    d, t = iso_local.split('T')
    return vn_date(d) + ' ' + t


def dt(minutes_ago=0):
    """datetime-local value (farm time); never earlier than today 00:05 (herd entry is today)."""
    t = now_vn() - timedelta(minutes=minutes_ago)
    floor = now_vn().replace(hour=0, minute=5, second=0, microsecond=0)
    return max(t, floor).strftime('%Y-%m-%dT%H:%M')


def day(offset=0):
    return (now_vn() + timedelta(days=offset)).date().isoformat()


def vn_date(iso):
    y, m, d = iso.split('-')
    return f'{d}/{m}/{y}'


class Ctx:
    def __init__(self, ui, fx, case_id, out):
        self.ui, self.fx, self.id, self.out = ui, fx, case_id, out
        self.observed, self.failures, self.shots = [], [], []
        self.p = None

    # ---- bookkeeping
    def note(self, text):
        self.observed.append(text)

    def check(self, ok, text):
        (self.observed if ok else self.failures).append(('OK ' if ok else 'FAIL ') + text)
        return ok

    def shot(self, label=''):
        name = f'{self.id}-R1{("-" + label) if label else ""}.png'
        self.p.screenshot(path=os.path.join(self.out, name), full_page=False)
        self.shots.append(name)

    def shot_if_missing(self):
        if not self.shots and self.p is not None:
            try:
                self.shot()
            except Exception:
                pass

    # ---- UI
    def as_(self, role):
        self.p = self.ui.login(role, self.fx.password)
        return self.p

    def go(self, path):
        self.p.goto(WEB + path)
        self.settle()

    def settle(self, ms=600):
        try:
            self.p.wait_for_load_state('networkidle', timeout=10000)
        except Exception:
            pass
        self.p.wait_for_timeout(ms)

    def scope(self):
        d = self.p.get_by_role('dialog')
        return d.last if d.count() else self.p

    def btn(self, name, exact=False, page=False):
        where = self.p if page else self.scope()
        where.get_by_role('button', name=name, exact=exact).first.click()
        self.settle()

    def has_btn(self, name, exact=False):
        return self.p.get_by_role('button', name=name, exact=exact).count() > 0

    def fill(self, label, value, exact=True):
        self.scope().get_by_label(label, exact=exact).first.fill(str(value))

    def select(self, label, text, exact=True):
        name = label.rstrip(' *')
        role = self.scope().get_by_role('combobox', name=name, exact=exact)
        loc = role.first if role.count() else self.scope().get_by_label(label, exact=exact).first
        opts, match = [], None
        for _ in range(20):  # options are loaded asynchronously from the catalogue
            opts = loc.locator('option').all_inner_texts()
            match = next((o for o in opts if text.lower() in o.lower()), None)
            if match:
                break
            self.p.wait_for_timeout(300)
        if match is None:
            raise AssertionError(f'option "{text}" not in {label}: {opts[:8]}')
        loc.select_option(label=match)

    def select_first(self, label):
        loc = self.scope().get_by_role('combobox', name=label, exact=True).first
        for _ in range(20):
            opts = loc.locator('option').all_inner_texts()
            real = [o for o in opts if o and not o.startswith('Chọn')]
            if real:
                loc.select_option(label=real[0])
                return real[0]
            self.p.wait_for_timeout(300)
        raise AssertionError(f'no option in {label}')

    def radio(self, name):
        self.scope().get_by_role('radio', name=name).first.check(force=True)

    def tick(self, name):
        self.scope().get_by_role('checkbox', name=name).first.check(force=True)

    def multi(self, button, option):
        """Pop-over multi select (e.g. Chuồng on the schedule form)."""
        self.p.get_by_role('button', name=button, exact=True).first.click()
        self.p.get_by_role('checkbox', name=re.compile(re.escape(option))).first.check(force=True)
        if self.p.get_by_role('button', name='Đóng danh sách').count():
            self.p.get_by_role('button', name='Đóng danh sách').first.click()
        self.settle()

    def text(self):
        return self.p.locator('body').inner_text()

    def seen(self, *parts):
        t = self.text()
        return all(x in t for x in parts)

    def dialog_open(self):
        return self.p.get_by_role('dialog').count() > 0

    def calls(self, fragment, method='POST'):
        return [n for n in self.ui.net if fragment in n['path'] and n['method'] == method]

    def mark(self):
        return len(self.ui.net)

    def calls_since(self, mark, fragment=''):
        return [n for n in self.ui.net[mark:] if fragment in n['path']]

    # ---- API read-back
    def api(self, role='OWNER'):
        return self.fx.api[role]

    def prof(self, key):
        c = self.fx.c(key)
        return self.api().call('GET', f'{self.fx.root}/cattle/{c["id"]}', quiet=True)

    def code(self, key):
        return self.fx.c(key)['code']

    def growth(self, key):
        c = self.fx.c(key)
        return self.api().call('GET', f'{self.fx.root}/cattle/{c["id"]}/growth', quiet=True)

    def cases_of(self, key):
        c = self.fx.c(key)
        return self.api().call('GET', f'{self.fx.root}/health-cases/cattle/{c["id"]}', quiet=True)

    def repro(self, key):
        c = self.fx.c(key)
        return self.api().call('GET', f'{self.fx.root}/cattle/{c["id"]}/reproduction-history', quiet=True)


def items(payload):
    if isinstance(payload, list):
        return payload
    if isinstance(payload, dict):
        for k in ('items', 'history', 'records', 'rows', 'content', 'events', 'timeline'):
            if isinstance(payload.get(k), list):
                return payload[k]
    return []


# =====================================================================================================  FE-08
def growth_record(ctx, key, weight=None, bcs=None, on=None, note=None):
    ctx.go(f'/cattle/{ctx.code(key)}?tab=growth')
    ctx.btn('Ghi nhận cân & BCS', page=True)
    if on:
        ctx.fill('Ngày đo', on)
    if weight is not None:
        ctx.fill('Cân nặng', weight)
    if bcs:
        ctx.select('Điểm thể trạng BCS', bcs)
    if note:
        ctx.fill('Ghi chú', note)
    m = ctx.mark()
    ctx.btn('Lưu đánh giá')
    return m


@case('FE08-INT-01', 'Ghi cân và BCS, đọc lại ở hồ sơ, Đàn bò và Cân nặng & thể trạng')
def fe08_01(ctx):
    ctx.as_('MANAGER')
    growth_record(ctx, 'ST1', weight=352, bcs='3,0', note='Cân định kỳ')
    ctx.check(ctx.seen('Đã lưu'), 'toast MSG-FE08-01 shown')
    ctx.check(not ctx.dialog_open(), 'dialog closed')
    ctx.shot('ho-so')
    p = ctx.prof('ST1')
    ctx.check(float(p['latestWeightKg']) == 352 and float(p['latestBcs'] or 0) == 3.0, f'profile latest 352 kg BCS 3 (got {p["latestWeightKg"]}, {p["latestBcs"]})')
    ctx.go('/can-nang')
    ctx.check(ctx.seen(ctx.code('ST1')) and '352' in ctx.text(), 'growth herd list shows 352 kg')
    ctx.shot('can-nang')


@case('FE08-INT-02', 'Lưu khi không nhập cân nặng và BCS')
def fe08_02(ctx):
    ctx.as_('MANAGER')
    before = len(items(ctx.growth('ST2')))
    m = growth_record(ctx, 'ST2')
    ctx.check(ctx.dialog_open(), 'dialog stays open')
    ctx.check(ctx.seen('cân nặng') or ctx.seen('BCS'), 'message asks for weight or BCS (MSG-FE08-02)')
    ctx.shot()
    ctx.check(len(items(ctx.growth('ST2'))) == before, 'no growth record created')
    ctx.note(f'POST calls: {ctx.calls_since(m, "/growth")}')


@case('FE08-INT-03', 'Cân nặng ngoài 1–1.500 kg bị chặn')
def fe08_03(ctx):
    ctx.as_('MANAGER')
    before = len(items(ctx.growth('ST2')))
    growth_record(ctx, 'ST2', weight='1500.1')
    ctx.check(ctx.dialog_open() and ctx.seen('1.500'), '1500.1 kg rejected with range message (MSG-FE08-03)')
    ctx.shot('1500-1')
    ctx.fill('Cân nặng', '0')
    ctx.btn('Lưu đánh giá')
    ctx.check(ctx.dialog_open(), '0 kg rejected')
    ctx.shot('0kg')
    ctx.check(len(items(ctx.growth('ST2'))) == before, 'no growth record created')


@case('FE08-INT-04', 'Ngày đo ở tương lai bị chặn')
def fe08_04(ctx):
    ctx.as_('MANAGER')
    before = len(items(ctx.growth('ST2')))
    growth_record(ctx, 'ST2', weight=310, on=day(1))
    ctx.check(ctx.dialog_open() and ctx.seen('tương lai'), 'future date rejected (MSG-COM-07)')
    ctx.shot()
    ctx.check(len(items(ctx.growth('ST2'))) == before, 'no growth record created')


@case('FE08-INT-05', 'Chênh trên 20% phải xác nhận: Hủy không lưu, Xác nhận thì lưu')
def fe08_05(ctx):
    ctx.as_('MANAGER')
    before = len(items(ctx.growth('ST2')))
    growth_record(ctx, 'ST2', weight=367)
    ctx.check(ctx.seen('20'), 'confirmation MSG-FE08-04 shown for 305 → 367 kg (+20.3%)')
    ctx.shot('hoi-xac-nhan')
    ctx.btn('Quay lại', exact=True)
    ctx.check(len(items(ctx.growth('ST2'))) == before, 'Quay lại: nothing saved')
    ctx.btn('Lưu đánh giá')
    names = [b for b in ctx.scope().get_by_role('button').all_inner_texts()]
    ctx.note('confirm buttons: ' + ', '.join(names))
    yes = next((b for b in names if re.search(r'Vẫn lưu|Lưu|Xác nhận', b) and 'Hủy' not in b), None)
    if yes is None:
        raise AssertionError('no confirm button in ' + str(names))
    ctx.btn(yes, exact=True)
    ctx.settle(800)
    rows = items(ctx.growth('ST2'))
    ctx.check(len(rows) == before + 1, 'record saved after confirmation')
    ctx.check(float(ctx.prof('ST2')['latestWeightKg']) == 367, 'latest weight 367 kg')
    ctx.shot('da-luu')


@case('FE08-INT-06', 'Chênh đúng 20% lưu không cần xác nhận')
def fe08_06(ctx):
    ctx.as_('MANAGER')
    growth_record(ctx, 'ST5', weight=378)
    ctx.check(not ctx.dialog_open(), '315 → 378 kg (+20.0%) saved without confirmation')
    ctx.shot()
    ctx.check(float(ctx.prof('ST5')['latestWeightKg']) == 378, 'latest weight 378 kg')


@case('FE08-INT-07', 'Kỹ thuật viên chỉ xem, không ghi được cân')
def fe08_07(ctx):
    ctx.as_('TECHNICIAN')
    ctx.go(f'/cattle/{ctx.code("ST1")}?tab=growth')
    ctx.check(not ctx.has_btn('Ghi nhận cân & BCS'), 'no record button for Technician')
    ctx.shot()
    try:
        ctx.api('TECHNICIAN').call('POST', f'{ctx.fx.root}/cattle/{ctx.fx.c("ST1")["id"]}/growth',
                                   {'measuredAt': dt(5) + ':00+07:00', 'weightKg': 355, 'acknowledgedLargeChange': False})
        ctx.check(False, 'API accepted a Technician record')
    except ApiError as e:
        ctx.check(e.status == 403, f'API refuses Technician: HTTP {e.status} {e.code}')


@case('FE08-INT-08', 'Màn Cân nặng & thể trạng: tìm bò và mở hồ sơ')
def fe08_08(ctx):
    ctx.as_('OWNER')
    ctx.go('/can-nang')
    box = ctx.p.get_by_role('searchbox').first if ctx.p.get_by_role('searchbox').count() else ctx.p.get_by_role('textbox').nth(1)
    box.fill(ctx.code('ST5'))
    ctx.settle()
    ctx.check(ctx.seen(ctx.code('ST5')) and not ctx.seen(ctx.code('ST4')), 'search narrows the list to ST5')
    ctx.shot('loc')
    ctx.p.get_by_text(ctx.code('ST5')).first.click()
    ctx.settle()
    ctx.check(ctx.code('ST5') in ctx.p.url or ctx.seen('Ghi nhận cân'), 'row opens the record for ST5')
    ctx.shot('mo')


@case('FE08-INT-09', 'Sửa cân nặng, lịch sử ghi Đã sửa và cân gần nhất đổi')
def fe08_09(ctx):
    ctx.as_('MANAGER')
    ctx.go(f'/cattle/{ctx.code("ST1")}?tab=growth')
    ctx.p.get_by_role('row').filter(has_text='352').get_by_role('button', name='Sửa').first.click()
    ctx.settle()
    ctx.fill('Cân nặng mới', 350)
    ctx.fill('Ghi chú', 'Nhập nhầm số')
    ctx.btn('Lưu chỉnh sửa')
    ctx.check(ctx.seen('Đã sửa'), 'history shows Đã sửa')
    ctx.shot()
    ctx.check(float(ctx.prof('ST1')['latestWeightKg']) == 350, 'latest weight 350 kg')


@case('FE08-INT-10', 'Xóa lần cân, cân gần nhất về lần cân nhập đàn')
def fe08_10(ctx):
    ctx.as_('MANAGER')
    ctx.go(f'/cattle/{ctx.code("ST1")}?tab=growth')
    ctx.p.get_by_role('row').filter(has_text='350').get_by_role('button', name='Xóa').first.click()
    ctx.settle()
    ctx.btn('Xóa', exact=True)
    ctx.check(ctx.seen('Đã xóa') or not ctx.dialog_open(), 'delete confirmed (MSG-FE08-06)')
    ctx.shot()
    ctx.check(float(ctx.prof('ST1')['latestWeightKg']) == 320, 'latest weight back to entry 320 kg')


# =====================================================================================================  FE-09
def schedule_form(ctx, name, doses, interval, pen='IT vỗ béo', vaccine='Tụ huyết trùng IT'):
    ctx.go('/tiem-phong/quan-ly?id=new')
    ctx.fill('Tên lịch', name)
    ctx.select('Vắc-xin (danh mục trại)', vaccine)
    ctx.fill('Chọn ngày', day(0))
    ctx.fill('Số mũi', doses)
    if interval is not None:
        ctx.fill('Cách giữa mũi', interval)
    if pen:
        ctx.multi('Chuồng', pen)


@case('FE09-INT-02', 'Tạo lịch 2 mũi cho chuồng IT-VB, mũi dự kiến hiện trên hồ sơ bò')
def fe09_01(ctx):
    ctx.as_('MANAGER')
    schedule_form(ctx, 'THT đợt IT', 2, 28)
    ctx.shot('form')
    ctx.btn('Lưu lịch', page=True)
    ctx.check(ctx.seen('THT đợt IT'), 'schedule listed (MSG-FE09-01)')
    ctx.shot('danh-sach')
    s = [x for x in items(ctx.api().call('GET', f'{ctx.fx.root}/vaccination-schedules', quiet=True)) if x.get('name') == 'THT đợt IT' or x.get('scheduleName') == 'THT đợt IT']
    ctx.check(len(s) == 1, 'API has one ACTIVE schedule THT đợt IT')
    ctx.go(f'/cattle/{ctx.code("ST2")}?tab=vaccine')
    ctx.check(ctx.seen('THT đợt IT'), 'profile of ST2 lists the planned dose')
    ctx.shot('ho-so')


@case('FE09-INT-03', 'Tạo lịch khi để trống tên')
def fe09_02(ctx):
    ctx.as_('MANAGER')
    m = None
    schedule_form(ctx, '', 1, None)
    m = ctx.mark()
    ctx.btn('Lưu lịch', page=True)
    ctx.check(ctx.seen('Tên lịch') and 'tiem-phong/quan-ly' in ctx.p.url, 'name required (MSG-COM-06), form stays')
    ctx.check(not [c for c in ctx.calls_since(m, 'vaccination-schedules') if c['status'] < 400], 'no schedule created')
    ctx.shot()


@case('FE09-INT-04', 'Tạo lịch trùng tên lịch đang chạy')
def fe09_03(ctx):
    ctx.as_('MANAGER')
    schedule_form(ctx, 'THT đợt IT', 1, None)
    m = ctx.mark()
    ctx.btn('Lưu lịch', page=True)
    ctx.check(ctx.seen('đã có') or ctx.seen('đã tồn tại') or ctx.seen('trùng'), 'duplicate name rejected (MSG-FE09-10)')
    ctx.note(str(ctx.calls_since(m, 'vaccination-schedules')))
    ctx.shot()


@case('FE09-INT-01', 'Kỹ thuật viên không quản lý được lịch tiêm')
def fe09_04(ctx):
    ctx.as_('TECHNICIAN')
    ctx.go('/tiem-phong/quan-ly')
    ctx.check(not ctx.has_btn('Tạo lịch mới') and not ctx.has_btn('Lưu lịch'), 'no create / save for Technician')
    ctx.shot()


@case('FE09-INT-07', 'Ghi nhận mũi 1 cho cả chuồng: mũi đã tiêm, ngưng thịt trên hồ sơ')
def fe09_05(ctx):
    ctx.as_('MANAGER')
    ctx.go('/tiem-phong')
    ctx.p.get_by_role('button', name=re.compile('^Đến hạn trong')).first.click()
    ctx.settle()
    ctx.p.get_by_role('checkbox').nth(0).check(force=True)  # header checkbox: every due dose of the tab
    ctx.settle()
    ctx.shot('chon')
    names = ctx.p.get_by_role('button').all_inner_texts()
    rec = next((n for n in names if n.startswith('Ghi nhận') and 'mũi đã chọn' in n), None)
    if not rec:
        raise AssertionError('no "Ghi nhận n mũi đã chọn" button: ' + str(names[:20]))
    ctx.btn(rec, exact=True, page=True)
    ctx.fill('Thời điểm tiêm *', dt(30)) if ctx.p.get_by_label('Thời điểm tiêm *').count() else ctx.fill('Thời điểm tiêm', dt(30), exact=False)
    save = next(n for n in ctx.p.get_by_role('button').all_inner_texts() if n.startswith('Lưu') and 'mũi tiêm' in n)
    ctx.shot('form')
    ctx.btn(save, exact=True, page=True)
    ctx.check(ctx.seen('mũi tiêm') or ctx.seen('đã ghi'), 'success notice (MSG-FE09-04)')
    ctx.shot('xong')
    p = ctx.prof('ST2')
    ctx.check(p.get('withdrawalEndDate') == day(14), f'ST2 withdrawal until {day(14)} (got {p.get("withdrawalEndDate")})')
    ctx.go(f'/cattle/{ctx.code("ST2")}?tab=vaccine')
    ctx.check(ctx.seen(vn_date(day(14))), 'profile shows the withdrawal end date')
    ctx.shot('ho-so')


@case('FE09-INT-08', 'Ghi tiêm từ hồ sơ với thời điểm ở tương lai')
def fe09_06(ctx):
    ctx.as_('MANAGER')
    ctx.go(f'/tiem-phong/ghi-nhan?cattle={ctx.code("ST3")}')
    ctx.select('Vắc-xin', 'Tụ huyết trùng IT')
    fut = (now_vn() + timedelta(hours=2)).strftime('%Y-%m-%dT%H:%M')
    ctx.fill('Thời điểm tiêm', fut, exact=False)
    m = ctx.mark()
    save = next(n for n in ctx.p.get_by_role('button').all_inner_texts() if n.startswith('Lưu'))
    ctx.btn(save, exact=True, page=True)
    ctx.check(ctx.seen('tương lai'), 'future time rejected (MSG-COM-07)')
    ctx.check(not [c for c in ctx.calls_since(m, '/vaccinations') if c['status'] < 400], 'nothing saved')
    ctx.shot()


@case('FE09-INT-09', 'Ghi mũi tiêm lịch sử: không tính ngưng thịt')
def fe09_07(ctx):
    ctx.as_('MANAGER')
    ctx.go(f'/tiem-phong/ghi-nhan?cattle={ctx.code("CW5")}')
    ctx.select('Vắc-xin', 'Tụ huyết trùng IT')
    ctx.radio('Nhập lịch sử')
    ctx.settle()
    ctx.shot('form')
    save = next(n for n in ctx.p.get_by_role('button').all_inner_texts() if n.startswith('Lưu'))
    m = ctx.mark()
    ctx.btn(save, exact=True, page=True)
    ctx.check([c for c in ctx.calls_since(m, '/vaccinations') if c['status'] < 400], 'historical record saved')
    p = ctx.prof('CW5')
    ctx.check(p.get('withdrawalEndDate') in (None, ''), f'no withdrawal date for historical record (got {p.get("withdrawalEndDate")})')
    ctx.go(f'/cattle/{ctx.code("CW5")}?tab=vaccine')
    ctx.shot('ho-so')


@case('FE09-INT-11', 'Sửa liều bản ghi tiêm, lịch sử hiện liều mới')
def fe09_08(ctx):
    ctx.as_('MANAGER')
    ctx.go(f'/cattle/{ctx.code("ST2")}?tab=vaccine')
    ctx.p.get_by_role('button', name='Sửa').first.click()
    ctx.settle()
    ctx.fill('Liều mới', '3')
    ctx.fill('Ghi chú', 'Ghi sai liều')
    ctx.btn('Lưu', exact=True)
    ctx.check(ctx.seen('3 ml'), 'history shows 3 ml (MSG-FE09-08)')
    ctx.shot()


@case('FE09-INT-12', 'Xóa bản ghi tiêm: mũi theo lịch trở lại chưa tiêm, ngưng thịt tính lại')
def fe09_09(ctx):
    ctx.as_('MANAGER')
    ctx.go(f'/cattle/{ctx.code("ST3")}?tab=vaccine')
    ctx.p.get_by_role('button', name='Xóa').first.click()
    ctx.settle()
    ctx.btn('Xóa', exact=True)
    ctx.check(ctx.has_btn('Ghi nhận'), 'scheduled dose 1 is due again (Ghi nhận button back)')
    p = ctx.prof('ST3')
    ctx.check(p.get('withdrawalEndDate') in (None, ''), f'withdrawal recomputed to none (got {p.get("withdrawalEndDate")})')
    ctx.shot()


@case('FE09-INT-05', 'Sửa khoảng cách mũi của lịch chưa tiêm: ngày dự kiến mũi 2 đổi trên hồ sơ')
def fe09_05_edit(ctx):
    ctx.as_('MANAGER')
    schedule_form(ctx, 'LMLM IT', 2, 21, pen='IT sinh sản')
    ctx.btn('Lưu lịch', page=True)
    ctx.go('/tiem-phong/quan-ly')
    ctx.select('Lịch tiêm', 'LMLM IT')
    ctx.settle()
    ctx.fill('Cách giữa mũi', 30)
    ctx.shot('sua')
    ctx.btn('Lưu thay đổi', page=True)
    ctx.go(f'/cattle/{ctx.code("CW1")}?tab=vaccine')
    ctx.check(ctx.seen(vn_date(day(30))) and not ctx.seen(vn_date(day(21))), f'dose 2 now due {vn_date(day(30))} instead of {vn_date(day(21))}')
    ctx.shot('ho-so')


@case('FE09-INT-06', 'Dừng lịch: hỏi xác nhận, hủy mũi chưa tiêm, giữ mũi đã tiêm')
def fe09_10(ctx):
    ctx.as_('MANAGER')
    ctx.go('/tiem-phong/quan-ly')
    ctx.select('Lịch tiêm', 'THT đợt IT')
    ctx.settle()
    ctx.btn('Dừng lịch', page=True)
    ctx.shot('hoi')
    if ctx.scope().get_by_label('Lý do', exact=False).count():
        ctx.scope().get_by_label('Lý do', exact=False).first.fill('Kết thúc đợt tiêm')
    ctx.btn('Dừng lịch', exact=True)
    ctx.check(ctx.seen('dừng') or ctx.seen('Đã dừng'), 'schedule stopped (MSG-FE09-03)')
    s = [x for x in items(ctx.api().call('GET', f'{ctx.fx.root}/vaccination-schedules', quiet=True)) if 'THT đợt IT' in (x.get('name'), x.get('scheduleName'))]
    ctx.check(bool(s) and s[0].get('status') not in (None, 'ACTIVE'), f'API schedule status {s[0].get("status") if s else None}')
    ctx.go(f'/cattle/{ctx.code("ST2")}?tab=vaccine')
    ctx.check(ctx.seen('3 ml'), 'given dose of ST2 kept')
    ctx.shot('ho-so')


@case('FE09-INT-10', 'Tra cứu lịch sử tiêm theo mã bò')
def fe09_11(ctx):
    ctx.as_('OWNER')
    ctx.go('/tiem-phong/lich-su')
    ctx.p.get_by_label('Tìm mã hiển thị, số tai').fill(ctx.code('ST2'))
    ctx.settle()
    ctx.check(ctx.seen(ctx.code('ST2')) and not ctx.seen(ctx.code('ST5')), 'history filtered to ST2')
    ctx.shot()


# =====================================================================================================  FE-10
def open_case(ctx, key, signs='Sốt, bỏ ăn', severity='Trung bình', temp=None):
    ctx.go(f'/cattle/{ctx.code(key)}?tab=health')
    ctx.btn('Mở ca sức khỏe', page=True)
    STATE[key + '-open'] = dt(240)
    try:
        ctx.fill('Thời điểm quan sát *', STATE[key + '-open'])
    except Exception:
        ctx.fill('Thời điểm quan sát', STATE[key + '-open'], exact=False)
    if temp is not None:
        ctx.fill('Thân nhiệt', temp, exact=False)
    if signs:
        ctx.fill('Dấu hiệu / mô tả *', signs) if ctx.scope().get_by_label('Dấu hiệu / mô tả *').count() else ctx.fill('Dấu hiệu', signs, exact=False)
    if severity:
        try:
            ctx.select('Mức độ *', severity)
        except Exception:
            ctx.radio(severity)
    m = ctx.mark()
    ctx.btn('Mở ca', exact=True)
    return m


@case('FE10-INT-02', 'Mở ca sức khỏe: ca hiện ở hồ sơ, Sức khỏe & Điều trị và Đàn bò')
def fe10_01(ctx):
    ctx.as_('MANAGER')
    open_case(ctx, 'ST3', temp='40,2')
    ctx.check(ctx.seen('HC-') or ctx.seen('Đang mở'), 'case opened (MSG-FE10-01)')
    ctx.shot('ho-so')
    cs = items(ctx.cases_of('ST3'))
    ctx.check(any((c.get('status') or '').upper() == 'OPEN' for c in cs) or 'OPEN' in str(ctx.cases_of('ST3')), 'API: OPEN case for ST3')
    ctx.go('/suc-khoe')
    ctx.check(ctx.seen(ctx.code('ST3')), 'case listed on Sức khỏe & Điều trị')
    ctx.shot('danh-sach')


@case('FE10-INT-01', 'Kỹ thuật viên xem danh sách ca và chi tiết ca, không có thao tác ghi')
def fe10_view(ctx):
    ctx.as_('TECHNICIAN')
    ctx.go('/suc-khoe')
    ctx.check(ctx.seen(ctx.code('ST3')), 'ST3 case listed for Technician')
    ctx.shot('danh-sach')
    ctx.go(f'/cattle/{ctx.code("ST3")}?tab=health')
    ctx.check(ctx.seen('Sốt'), 'case detail visible')
    ctx.check(not ctx.has_btn('Ghi điều trị') and not ctx.has_btn('Cập nhật ca bệnh') and not ctx.has_btn('Mở ca sức khỏe'), 'no write buttons')
    ctx.shot('chi-tiet')


@case('FE10-INT-03', 'Mở ca khi để trống dấu hiệu và mức độ')
def fe10_02(ctx):
    ctx.as_('MANAGER')
    m = open_case(ctx, 'ST5', signs='', severity=None)
    ctx.check(ctx.dialog_open(), 'dialog stays open (MSG-COM-06)')
    ctx.check(not [c for c in ctx.calls_since(m, 'health-cases') if c['status'] < 400], 'no case created')
    ctx.shot()


@case('FE10-INT-04', 'Thân nhiệt 45,1 °C bị chặn')
def fe10_03(ctx):
    ctx.as_('MANAGER')
    m = open_case(ctx, 'ST5', temp='45,1')
    ctx.check(ctx.dialog_open() and (ctx.seen('45') or ctx.seen('Thân nhiệt')), 'temperature rejected (MSG-FE10-06)')
    ctx.check(not [c for c in ctx.calls_since(m, 'health-cases') if c['status'] < 400], 'no case created')
    ctx.shot()


def update_case(ctx, key, progress='Tốt hơn', desc='Đỡ sốt, ăn lại', status=None, outcome=None, ago=60):
    ctx.go(f'/cattle/{ctx.code(key)}?tab=health')
    ctx.btn('Cập nhật ca bệnh', page=True)
    STATE[key + '-upd'] = dt(ago)
    ctx.fill('Thời điểm', STATE[key + '-upd'])
    if progress:
        ctx.radio(progress)
    if desc is not None:
        ctx.fill('Mô tả', desc)
    if status:
        ctx.radio(status)
        ctx.settle(300)
    if outcome:
        try:
            ctx.radio(outcome)
        except Exception:
            ctx.select('Kết quả', outcome, exact=False)
    m = ctx.mark()
    names = ctx.scope().get_by_role('button').all_inner_texts()
    ctx.btn('Xác nhận đóng ca' if 'Xác nhận đóng ca' in names else 'Lưu cập nhật', exact=True)
    return m


@case('FE10-INT-05', 'Thêm lần theo dõi, ca vẫn đang mở')
def fe10_04(ctx):
    ctx.as_('MANAGER')
    update_case(ctx, 'ST3')
    STATE['ST3-follow'] = STATE['ST3-upd']
    ctx.check(not ctx.dialog_open(), 'follow-up saved (MSG-FE10-02)')
    ctx.check(ctx.seen('Đỡ sốt'), 'follow-up shown in the case history')
    ctx.shot()


@case('FE10-INT-06', 'Cập nhật giữ trạng thái nhưng để trống diễn biến')
def fe10_05(ctx):
    ctx.as_('MANAGER')
    m = update_case(ctx, 'ST3', progress=None, desc='')
    ctx.check(ctx.dialog_open(), 'dialog stays open (MSG-COM-06)')
    ctx.check(not [c for c in ctx.calls_since(m, 'observations') if c['status'] < 400], 'no observation saved')
    ctx.shot()


def treat(ctx, key, medicine=True, course=3, withdrawal=None):
    ctx.go(f'/cattle/{ctx.code(key)}?tab=health')
    ctx.btn('Ghi điều trị', page=True)
    if medicine:
        ctx.select('Thuốc (danh mục trại)', 'Penicillin', exact=False)
    ctx.fill('Liều mỗi lần', '20')
    try:
        ctx.select('Đơn vị liều', 'ml', exact=False)
    except Exception:
        pass
    try:
        ctx.select('Đường dùng', 'bắp', exact=False)
    except Exception:
        pass
    when = dt(30)
    if medicine:
        STATE[key + '-treat'] = when
    ctx.fill('Thời điểm bắt đầu', when, exact=False)
    ctx.fill('Số ngày dùng (mỗi ngày 1 lần)', course)
    if withdrawal is not None:
        ctx.fill('Ngưng sử dụng (ngày)', withdrawal)
    m = ctx.mark()
    ctx.btn('Lưu điều trị')
    return m


@case('FE10-INT-10', 'Ghi điều trị 3 ngày, ngưng thịt cập nhật ở hồ sơ')
def fe10_06(ctx):
    ctx.as_('MANAGER')
    treat(ctx, 'ST3')
    end = day(2 + 30)
    ctx.check(ctx.seen(vn_date(end)), f'withdrawal end {vn_date(end)} shown (MSG-FE10-03)')
    ctx.shot()
    p = ctx.prof('ST3')
    ctx.check(p.get('withdrawalEndDate') == end, f'profile withdrawal {end} (got {p.get("withdrawalEndDate")})')


@case('FE10-INT-11', 'Ghi điều trị khi chưa chọn thuốc')
def fe10_07(ctx):
    ctx.as_('MANAGER')
    m = treat(ctx, 'ST3', medicine=False)
    ctx.check(ctx.dialog_open(), 'dialog stays open (MSG-COM-06)')
    ctx.check(not [c for c in ctx.calls_since(m, 'treatments') if c['status'] < 400], 'no treatment saved')
    ctx.shot()


@case('FE10-INT-12', 'Sửa số ngày ngưng của điều trị, ngày ngưng thịt đổi')
def fe10_08(ctx):
    ctx.as_('MANAGER')
    ctx.go(f'/cattle/{ctx.code("ST3")}?tab=health')
    ctx.p.get_by_role('button', name='Sửa bản ghi ' + shown(STATE['ST3-treat'])).first.click()
    ctx.settle()
    ctx.fill('Ngưng sử dụng (ngày)', 10)
    ctx.btn('Lưu', exact=True)
    end = day(2 + 10)
    ctx.check(ctx.prof('ST3').get('withdrawalEndDate') == end, f'withdrawal now {end} (MSG-FE10-11/12)')
    ctx.shot()


@case('FE10-INT-13', 'Không xóa được lần ghi mở ca')
def fe10_09(ctx):
    ctx.as_('MANAGER')
    ctx.go(f'/cattle/{ctx.code("ST3")}?tab=health')
    when = shown(STATE['ST3-open'])
    ctx.check(ctx.p.get_by_role('button', name='Sửa bản ghi ' + when).count() == 1, f'opening entry {when} listed with Sửa')
    ctx.check(ctx.p.get_by_role('button', name='Xóa bản ghi ' + when).count() == 0, 'opening entry has no Xóa (MSG-FE10-13)')
    ctx.check(ctx.p.get_by_role('button', name=re.compile('^Xóa bản ghi')).count() >= 1, 'later entries keep Xóa')
    ctx.shot()


@case('FE10-INT-14', 'Xóa lần theo dõi ghi nhầm: lần ghi biến mất khỏi diễn biến ca')
def fe10_void_follow(ctx):
    ctx.as_('MANAGER')
    ctx.go(f'/cattle/{ctx.code("ST3")}?tab=health')
    when = shown(STATE['ST3-follow'])
    ctx.p.get_by_role('button', name='Xóa bản ghi ' + when).first.click()
    ctx.settle()
    ctx.shot('hoi')
    ctx.btn('Xóa', exact=True)
    ctx.check(ctx.p.get_by_role('button', name='Sửa bản ghi ' + when).count() == 0, f'follow-up {when} removed (MSG-FE10-11)')
    ctx.shot('da-xoa')


@case('FE10-INT-07', 'Chuyển ca sang theo dõi dài hạn rồi đưa về đang mở')
def fe10_10(ctx):
    ctx.as_('MANAGER')
    update_case(ctx, 'ST3', status='Chuyển theo dõi dài hạn', ago=20)
    ctx.check(ctx.seen('dài hạn'), 'case under long-term monitoring (MSG-FE10-08)')
    ctx.shot('dai-han')
    update_case(ctx, 'ST3', status='Chuyển về đang mở', ago=15)
    ctx.check(ctx.seen('Đang mở'), 'case OPEN again (MSG-FE10-09)')
    ctx.shot('mo-lai')


@case('FE10-INT-08', 'Đóng ca khỏi rồi mở lại ca')
def fe10_11(ctx):
    ctx.as_('MANAGER')
    update_case(ctx, 'ST3', status='Đóng ca', outcome='Khỏi', ago=10)
    ctx.check(ctx.seen('Các ca trước'), 'closed case moves to previous cases (MSG-FE10-04)')
    ctx.shot('dong')
    ctx.btn('Mở lại ca', page=True)
    ctx.fill('Lý do mở lại *', 'Tái phát sốt') if ctx.scope().get_by_label('Lý do mở lại *').count() else ctx.fill('Lý do', 'Tái phát sốt', exact=False)
    ctx.btn('Mở lại ca', exact=True)
    ctx.check(ctx.seen('Đang mở') or ctx.has_btn('Cập nhật ca bệnh'), 'case OPEN again (MSG-FE10-14)')
    ctx.shot('mo-lai')


@case('FE10-INT-09', 'Đóng ca kết quả chết: tạo phiếu chết chờ xác nhận ở Xuất đàn, bò không nhận sự kiện mới')
def fe10_12(ctx):
    ctx.as_('MANAGER')
    open_case(ctx, 'ST4', signs='Bỏ ăn, nằm liệt', severity='Nặng')
    update_case(ctx, 'ST4', progress='Xấu hơn', desc='Bò chết', status='Đóng ca', outcome='Chết')
    ctx.shot('dong-chet')
    p = ctx.prof('ST4')
    ctx.check(p.get('exitPending') is True, 'ST4 has a pending death voucher (MSG-FE10-05)')
    ctx.as_('OWNER')
    ctx.go('/herd-exit')
    ctx.check(ctx.seen(ctx.code('ST4')) or ctx.seen('Chờ'), 'pending voucher visible on Xuất đàn')
    ctx.shot('xuat-dan')
    ctx.go(f'/cattle/{ctx.code("ST4")}?tab=growth')
    ctx.check(not ctx.has_btn('Ghi nhận cân & BCS'), 'no new event button (MSG-COM-17)')
    ctx.shot('ho-so')


# =====================================================================================================  FE-11
def estrus(ctx, key, minutes_ago, signs=('Đứng yên cho nhảy',)):
    ctx.go(f'/cattle/{ctx.code(key)}?tab=repro')
    ctx.btn('Ghi động dục', page=True)
    ctx.fill('Thời điểm quan sát', dt(minutes_ago) if minutes_ago is not None else (now_vn() + timedelta(hours=2)).strftime('%Y-%m-%dT%H:%M'))
    for s in signs:
        ctx.tick(s)
    m = ctx.mark()
    ctx.btn('Lưu động dục')
    return m


@case('FE11-INT-01', 'Màn Sinh sản liệt kê bò cái và mở hồ sơ sinh sản')
def fe11_01(ctx):
    ctx.as_('MANAGER')
    ctx.go('/sinh-san')
    ctx.check(ctx.seen(ctx.code('CW1')) and not ctx.seen(ctx.code('ST1')), 'worklist lists cows only')
    ctx.shot('danh-sach')
    ctx.p.get_by_text(ctx.code('CW1')).first.click()
    ctx.settle()
    ctx.check(ctx.seen('Trạng thái sinh sản'), 'opens the Sinh sản tab of CW1')
    ctx.shot('ho-so')


@case('FE11-INT-03', 'Ghi động dục: trạng thái Động dục và cửa sổ phối 8–12 giờ')
def fe11_02(ctx):
    ctx.as_('MANAGER')
    estrus(ctx, 'CW1', 240)
    ctx.check(ctx.seen('Động dục'), 'status Động dục (MSG-FE11-01)')
    ctx.shot()
    ctx.check('ESTRUS' in str(ctx.prof('CW1').get('reproductiveStatus')).upper() or 'HEAT' in str(ctx.prof('CW1').get('reproductiveStatus')).upper(),
              f'API status {ctx.prof("CW1").get("reproductiveStatus")}')


@case('FE11-INT-04', 'Ghi động dục lần hai trong 12 giờ: hỏi trùng, Hủy thì không lưu')
def fe11_03(ctx):
    ctx.as_('MANAGER')
    before = len(items(ctx.repro('CW1')))
    estrus(ctx, 'CW1', 120)
    ctx.check(ctx.seen('12') or ctx.seen('đã có'), 'duplicate warning MSG-FE11-03')
    ctx.shot()
    names = ctx.scope().get_by_role('button').all_inner_texts()
    no = next((n for n in names if n.strip() in ('Không', 'Hủy')), None)
    if no:
        ctx.btn(no, exact=True)
    ctx.check(len(items(ctx.repro('CW1'))) == before, 'no second estrus stored')


@case('FE11-INT-05', 'Ghi động dục ở tương lai')
def fe11_04(ctx):
    ctx.as_('MANAGER')
    m = estrus(ctx, 'CW3', None)
    ctx.check(ctx.dialog_open() and ctx.seen('tương lai'), 'future time rejected (MSG-COM-07)')
    ctx.check(not [c for c in ctx.calls_since(m, 'estrus') if c['status'] < 400], 'nothing saved')
    ctx.shot()


def breed(ctx, key, minutes_ago, link=True, semen='BRA-2026-0115'):
    ctx.go(f'/cattle/{ctx.code(key)}?tab=repro')
    ctx.btn('Ghi phối giống', page=True)
    if link and ctx.scope().get_by_label('Liên kết động dục').count():
        opts = ctx.scope().get_by_label('Liên kết động dục').locator('option').all_inner_texts()
        pick = next((o for o in opts if re.search(r'\d{2}/\d{2}', o)), None)
        if pick:
            ctx.scope().get_by_label('Liên kết động dục').select_option(label=pick)
    ctx.fill('Thời điểm phối', dt(minutes_ago))
    ctx.radio('Thụ tinh nhân tạo')
    ctx.settle(300)
    STATE[key + '-breed-semen'] = ctx.select_first('Giống tinh')
    ctx.fill('Mã ống tinh / lô tinh', semen)
    m = ctx.mark()
    ctx.btn('Lưu phối giống')
    return m


@case('FE11-INT-06', 'Thụ tinh nhân tạo liên kết lần động dục: trạng thái Đã phối, ngày dự kiến đẻ tạm tính')
def fe11_05(ctx):
    ctx.as_('MANAGER')
    breed(ctx, 'CW1', 60)
    names = ctx.scope().get_by_role('button').all_inner_texts() if ctx.dialog_open() else []
    yes = next((n for n in names if n.strip() in ('Vẫn lưu', 'Vẫn ghi', 'Có', 'Lưu')), None)
    if yes:
        ctx.note('confirm: ' + yes)
        ctx.btn(yes, exact=True)
    ctx.shot()
    p = ctx.prof('CW1')
    ctx.check('BRED' in str(p.get('reproductiveStatus')).upper(), f'API status BRED (got {p.get("reproductiveStatus")})')


@case('FE11-INT-07', 'Ghi phối trước thời điểm động dục đã liên kết')
def fe11_06(ctx):
    ctx.as_('MANAGER')
    estrus(ctx, 'CW3', 90)
    m = breed(ctx, 'CW3', 180)
    ctx.check(ctx.dialog_open() and (ctx.seen('trước') or ctx.seen('động dục')), 'breeding before estrus rejected (MSG-FE11-10)')
    ctx.check(not [c for c in ctx.calls_since(m, 'breeding') if c['status'] < 400], 'no breeding saved')
    ctx.shot()


@case('FE11-INT-08', 'Sửa mã tinh của lần phối')
def fe11_07(ctx):
    ctx.as_('MANAGER')
    ctx.go(f'/cattle/{ctx.code("CW1")}?tab=repro')
    ctx.p.get_by_role('row').filter(has_text='Phối giống').get_by_role('button', name=re.compile('^Sửa')).first.click()
    ctx.settle()
    ctx.fill('Mã tinh', 'BRA-2026-0116')
    if ctx.scope().get_by_label('Lý do', exact=False).count():
        ctx.scope().get_by_label('Lý do', exact=False).first.fill('Ghi sai mã tinh')
    if ctx.scope().get_by_label('Ghi chú').count():
        ctx.scope().get_by_label('Ghi chú').first.fill('Ghi sai mã tinh')
    ctx.btn('Lưu chỉnh sửa')
    ctx.check(ctx.seen('0116'), 'timeline shows the corrected semen batch (MSG-FE11-06)')
    ctx.shot()


@case('FE11-INT-09', 'Xóa lần động dục ghi nhầm')
def fe11_08(ctx):
    ctx.as_('MANAGER')
    ctx.go(f'/cattle/{ctx.code("CW3")}?tab=repro')
    ctx.p.get_by_role('row').filter(has_text='Động dục').get_by_role('button', name=re.compile('^Xóa')).first.click()
    ctx.settle()
    if ctx.scope().get_by_label('Lý do', exact=False).count():
        ctx.scope().get_by_label('Lý do', exact=False).first.fill('Ghi nhầm bò')
    ctx.btn('Xóa', exact=True)
    names = ctx.scope().get_by_role('button').all_inner_texts() if ctx.dialog_open() else []
    yes = next((n for n in names if n.strip() in ('Xóa', 'Có', 'Đồng ý')), None)
    if yes:
        ctx.btn(yes, exact=True)
    ctx.shot()
    ctx.check(not [e for e in items(ctx.repro('CW3')) if 'ESTRUS' in str(e).upper() and 'VALID' in str(e).upper()], 'estrus no longer valid')


@case('FE11-INT-02', 'Kỹ thuật viên chỉ xem sinh sản')
def fe11_09(ctx):
    ctx.as_('TECHNICIAN')
    ctx.go(f'/cattle/{ctx.code("CW1")}?tab=repro')
    ctx.check(not ctx.has_btn('Ghi động dục') and not ctx.has_btn('Ghi phối giống'), 'no record buttons for Technician')
    ctx.shot()


# =====================================================================================================  FE-12
def preg_check(ctx, key, minutes_ago, result='Có thai', months=None, link=True):
    ctx.go(f'/cattle/{ctx.code(key)}?tab=repro')
    ctx.btn('Ghi khám thai', page=True)
    if ctx.dialog_open() and ctx.scope().get_by_role('button', name='Vẫn ghi').count():
        ctx.btn('Vẫn ghi', exact=True)
    if link and ctx.scope().get_by_label('Lần phối liên kết').count():
        opts = ctx.scope().get_by_label('Lần phối liên kết').locator('option').all_inner_texts()
        pick = next((o for o in opts if re.search(r'\d{2}/\d{2}', o)), None)
        if pick:
            ctx.scope().get_by_label('Lần phối liên kết').select_option(label=pick)
    ctx.fill('Thời điểm khám', dt(minutes_ago))
    ctx.radio(result)
    if months:
        ctx.fill('Số tháng chửa', months, exact=False)
    m = ctx.mark()
    ctx.btn('Lưu kết quả khám')
    names = ctx.scope().get_by_role('button').all_inner_texts() if ctx.dialog_open() else []
    yes = next((n for n in names if n.strip() in ('Vẫn lưu', 'Vẫn ghi', 'Có', 'Lưu')), None)
    if yes:
        ctx.note('confirm: ' + yes)
        ctx.btn(yes, exact=True)
    return m


@case('FE12-INT-01', 'Khám thai trước thời điểm lần phối liên kết')
def fe12_01(ctx):
    ctx.as_('MANAGER')
    breed(ctx, 'CW2', 120, link=False)
    m = preg_check(ctx, 'CW2', 180)
    ctx.check(ctx.dialog_open(), 'check before breeding rejected (MSG-FE11-10)')
    ctx.check(not [c for c in ctx.calls_since(m, 'pregnancy-checks') if c['status'] < 400], 'no check saved')
    ctx.shot()


@case('FE12-INT-02', 'Khám có thai: trạng thái Mang thai và ngày dự kiến đẻ')
def fe12_02(ctx):
    ctx.as_('MANAGER')
    preg_check(ctx, 'CW2', 60)
    ctx.shot()
    p = ctx.prof('CW2')
    ctx.check('PREGNANT' in str(p.get('reproductiveStatus')).upper(), f'API status PREGNANT (got {p.get("reproductiveStatus")})')
    ctx.check(bool(p.get('expectedCalvingDate')), f'expected calving date {p.get("expectedCalvingDate")}')


@case('FE12-INT-03', 'Khám không có thai: bò về chờ phối')
def fe12_03(ctx):
    ctx.as_('MANAGER')
    breed(ctx, 'CW3', 60, link=False)
    preg_check(ctx, 'CW3', 30, result='Không có thai')
    ctx.shot()
    p = ctx.prof('CW3')
    ctx.check('PREGNANT' not in str(p.get('reproductiveStatus')).upper(), f'API status not pregnant (got {p.get("reproductiveStatus")})')


def preg_update(ctx, key, kind, minutes_ago, note='Bò ăn tốt, bụng to dần'):
    ctx.go(f'/cattle/{ctx.code(key)}?tab=repro')
    ctx.btn('Ghi diễn biến thai', page=True)
    try:
        ctx.radio(kind)
    except Exception:
        ctx.select('Loại', kind, exact=False)
    ctx.settle(300)
    for label in ('Thời điểm', 'Thời điểm ghi nhận'):
        if ctx.scope().get_by_label(label, exact=False).count():
            ctx.scope().get_by_label(label, exact=False).first.fill(dt(minutes_ago) if minutes_ago is not None else '')
            break
    for label in ('Mô tả', 'Ghi chú', 'Chi tiết'):
        if ctx.scope().get_by_label(label, exact=False).count():
            ctx.scope().get_by_label(label, exact=False).first.fill(note)
            break
    m = ctx.mark()
    names = ctx.scope().get_by_role('button').all_inner_texts()
    save = next(n for n in names if n.startswith('Lưu'))
    ctx.btn(save, exact=True)
    names = ctx.scope().get_by_role('button').all_inner_texts() if ctx.dialog_open() else []
    yes = next((n for n in names if n.strip() in ('Vẫn lưu', 'Có', 'Xác nhận')), None)
    if yes:
        ctx.btn(yes, exact=True)
    return m


@case('FE12-INT-04', 'Ghi diễn biến thai (theo dõi)')
def fe12_04(ctx):
    ctx.as_('MANAGER')
    m = preg_update(ctx, 'CW2', 'Theo dõi', 20)
    ctx.check(any(c['status'] < 400 for c in ctx.calls_since(m, '/updates')), 'update saved (MSG-FE12-03)')
    ctx.settle()
    ctx.p.get_by_text('Dòng thời gian sinh sản').first.scroll_into_view_if_needed()
    ctx.check(ctx.seen('Bò ăn tốt, bụng to dần'), 'timeline lists the pregnancy update')
    ctx.shot()


@case('FE12-INT-05', 'Ghi sẩy thai: kết thúc thai kỳ')
def fe12_05(ctx):
    ctx.as_('MANAGER')
    breed(ctx, 'CW4', 120, link=False)
    preg_check(ctx, 'CW4', 90)
    preg_update(ctx, 'CW4', 'Sẩy thai', 30, note='Sẩy thai')
    ctx.shot()
    p = ctx.prof('CW4')
    ctx.check('PREGNANT' not in str(p.get('reproductiveStatus')).upper(), f'pregnancy closed (status {p.get("reproductiveStatus")}) (MSG-FE12-04)')


def calving(ctx, key, minutes_ago, weight='26', mode='nháp'):
    ctx.go(f'/cattle/{ctx.code(key)}/sinh-san/de')
    ctx.fill('Thời điểm đẻ *', dt(minutes_ago)) if ctx.p.get_by_label('Thời điểm đẻ *').count() else ctx.fill('Thời điểm đẻ', dt(minutes_ago), exact=False)
    try:
        ctx.select('Kết quả *', 'Sống')
    except Exception:
        ctx.radio('Sống')
    try:
        ctx.select('Giới tính', 'Cái', exact=False)
    except Exception:
        try:
            ctx.radio('Cái')
        except Exception:
            pass
    ctx.fill('Cân sơ sinh', weight, exact=False)
    try:
        ctx.select('Hình thức đăng ký *', mode)
    except Exception:
        ctx.radio(re.compile(mode, re.I)) if False else None
    for label in ('Chuồng ban đầu *', 'Chuồng ban đầu'):
        if ctx.p.get_by_label(label, exact=True).count():
            try:
                ctx.select(label, 'IT-SS')
            except Exception:
                pass
            break
    for label in ('Mục đích nuôi *', 'Mục đích nuôi'):
        if ctx.p.get_by_label(label, exact=True).count():
            try:
                ctx.select(label, 'sinh sản')
            except Exception:
                pass
            break
    m = ctx.mark()
    ctx.btn('Lưu sự kiện đẻ', page=True)
    names = ctx.scope().get_by_role('button').all_inner_texts() if ctx.dialog_open() else []
    yes = next((n for n in names if n.strip() in ('Vẫn lưu', 'Có', 'Xác nhận', 'Lưu')), None)
    if yes:
        ctx.btn(yes, exact=True)
    return m


@case('FE12-INT-06', 'Cân sơ sinh 81 kg bị chặn')
def fe12_06(ctx):
    ctx.as_('MANAGER')
    m = calving(ctx, 'CW2', 10, weight='81')
    ctx.check(ctx.seen('80'), 'birth weight rejected (MSG-FE12-07)')
    ctx.check(not [c for c in ctx.calls_since(m, '/calvings') if c['status'] < 400], 'no calving saved')
    ctx.shot()


@case('FE12-INT-07', 'Đẻ 1 bê sống lưu nháp: thai kỳ kết thúc, bê chờ xác nhận ở Nhập đàn')
def fe12_07(ctx):
    ctx.as_('MANAGER')
    m = calving(ctx, 'CW2', 10, weight='26', mode='nháp')
    ctx.check(any(c['status'] < 400 for c in ctx.calls_since(m, '/calvings')), 'calving saved (MSG-FE12-05/09)')
    ctx.shot('su-kien-de')
    p = ctx.prof('CW2')
    ctx.check('PREGNANT' not in str(p.get('reproductiveStatus')).upper(), f'pregnancy closed (status {p.get("reproductiveStatus")})')
    ctx.as_('OWNER')
    ctx.go('/herd-entry')
    ctx.check(ctx.seen('chờ') or ctx.seen('Chờ') or ctx.seen(ctx.code('CW2')), 'pending calf visible on Nhập đàn')
    ctx.shot('nhap-dan')


@case('FE12-INT-09', 'Không xóa được khám thai khi đã có sự kiện đẻ phụ thuộc')
def fe12_08(ctx):
    ctx.as_('MANAGER')
    ctx.go(f'/cattle/{ctx.code("CW2")}?tab=repro')
    ctx.p.get_by_role('row').filter(has_text='Khám thai').get_by_role('button', name=re.compile('^Xóa')).first.click()
    ctx.settle()
    ctx.check(ctx.seen('phụ thuộc') or ctx.seen('đang được dùng') or ctx.seen('Sửa hoặc xóa') or ctx.seen('trước'), 'dependency message (MSG-FE11-07)')
    ctx.shot()


@case('FE12-INT-08', 'Kỹ thuật viên không ghi được sự kiện đẻ')
def fe12_09(ctx):
    ctx.as_('TECHNICIAN')
    ctx.go(f'/cattle/{ctx.code("CW5")}?tab=repro')
    ctx.check(not ctx.has_btn('Ghi sự kiện đẻ') and not ctx.has_btn('Ghi khám thai'), 'no record buttons for Technician')
    ctx.shot()


def explore(ui, fx, out):
    """Optional: screenshots of the main screens with the seeded data."""
    os.makedirs(os.path.join(out, 'explore'), exist_ok=True)
    page = ui.login('MANAGER', fx.password)
    for path, name in [('/can-nang', '03-growth'), ('/tiem-phong', '04-vacc'), ('/tiem-phong/quan-ly', '04b-manage'),
                       ('/suc-khoe', '05-health'), ('/sinh-san', '06-repro')]:
        try:
            page.goto(WEB + path)
            page.wait_for_load_state('networkidle')
            page.wait_for_timeout(800)
            page.screenshot(path=os.path.join(out, 'explore', name + '.png'), full_page=True)
            with open(os.path.join(out, 'explore', name + '.txt'), 'w') as fh:
                fh.write(page.locator('body').aria_snapshot())
        except Exception as exc:
            print('explore', path, exc)

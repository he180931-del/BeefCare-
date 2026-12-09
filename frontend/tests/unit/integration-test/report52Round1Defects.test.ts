import { describe, expect, it, vi } from 'vitest'
import { mapTimeline } from '../../../src/features/cattle/api/cattleTimeline'
import { herdEntryError } from '../../../src/features/herd-entry/api/herdEntryError'
import { createHerdExitBackendApi, type BackendTransport } from '../../../src/features/herd-exit/api/herdExitBackendApi'
import { BackendError } from '../../../src/shared/api/backendClient'
import { userFacingError } from '../../../src/shared/api/userFacingError'

// Regression tests for the cases that failed in Report 5.2 Integration Test Round 1 (AnNT, 09/12/2026).
describe('Report 5.2 integration Round 1 defects', () => {
  it('FE05-INT-06: a purpose change on the timeline shows the old → new purpose names', () => {
    const event = mapTimeline({ category: 'PURPOSE_STAGE', type: 'PROFILE_CHANGE', sourceId: 7, occurredAt: '2026-12-09T00:00:00+07:00', status: 'VALID', values: { fieldGroup: 'PURPOSE', oldValue: '1952', newValue: '1963', oldLabel: 'Vỗ béo', newLabel: 'Vỗ béo nhanh QA', reason: 'Đổi mục tiêu' } }, 0)
    expect(event.title).toBe('Đổi mục đích sản xuất: Vỗ béo → Vỗ béo nhanh QA')
    expect(event.detail).toBe('Lý do: Đổi mục tiêu')
  })

  it('FE06-INT-04: a duplicate ear tag on posting shows MSG-FE05-02, not the generic line', () => {
    const error = new BackendError(422, { code: 'MSG-FE05-02', params: { ear_tag: 'qa-tag-201' }, message: 'Số thẻ tai qa-tag-201 đã được dùng cho một con bò đang nuôi khác trong trại.' })
    expect(herdEntryError(error)).toBe('Số thẻ tai qa-tag-201 đã được dùng cho một con bò đang nuôi khác trong trại.')
  })

  it('FE13-INT-03: an exit date before the earliest date shows MSG-FE13-03', () => {
    const error = new BackendError(422, { code: 'MSG-FE13-03', params: { earliest_date: '2026-12-01' }, message: 'Ngày xuất phải nằm trong khoảng từ 2026-12-01 đến hôm nay.' })
    expect(userFacingError(error)).toBe('Ngày xuất phải nằm trong khoảng từ 2026-12-01 đến hôm nay.')
  })

  it('FE16-INT-05: saving a stale correction shows MSG-COM-05', () => {
    expect(userFacingError(new BackendError(409, { code: 'MSG-COM-05', message: 'Bản ghi này đã bị thay đổi. Vui lòng tải lại và kiểm tra trước khi thử lại.' })))
      .toBe('Bản ghi này đã bị thay đổi. Vui lòng tải lại và kiểm tra trước khi thử lại.')
  })

  it('FE13-INT-02: Bỏ nháp deletes the draft with its version and an Idempotency-Key', async () => {
    const root = '/api/farms/1/exit-vouchers'
    const get = vi.fn(async (): Promise<unknown> => ({ vouchers: [{ id: 4, code: 'PX-2026-0004', version: 2, status: 'DRAFT' }] }))
    const command = vi.fn<BackendTransport['command']>().mockResolvedValue(undefined)
    const api = createHerdExitBackendApi({ farmId: 1, transport: { get, command, farmPath: (id, suffix = '') => `/api/farms/${id}${suffix}` } })
    await api.discard('PX-2026-0004', 2, 4)
    expect(get).not.toHaveBeenCalled()
    expect(command).toHaveBeenCalledWith(`${root}/4?expectedVersion=2`, undefined, expect.objectContaining({ method: 'DELETE', key: expect.stringMatching(/^beefcare-exit-discard-/) }))
    await expect(api.discard('PX-2026-0004', undefined, 4)).rejects.toThrow('Thiếu phiên bản hợp lệ')
  })

  it('FE13-INT-02 (R2): a new voucher identical to a discarded draft is not a replay of it', async () => {
    const get = vi.fn(async (): Promise<unknown> => [])
    const command = vi.fn<BackendTransport['command']>().mockResolvedValue({ voucher: { id: 9, code: 'PX-2026-0009', version: 0, status: 'DRAFT' } })
    const api = createHerdExitBackendApi({ farmId: 1, transport: { get, command, farmPath: (id, suffix = '') => `/api/farms/${id}${suffix}` } })
    const record = { type: 'Bán' as const, date: '2026-12-09', draft: { buyerId: '7' } }
    await api.save({ record, attempt: 'form-1' })
    await api.save({ record, attempt: 'form-1' })
    await api.save({ record, attempt: 'form-2' })
    const keys = command.mock.calls.map((call) => call[2]?.key)
    expect(keys[0]).toBe(keys[1])
    expect(keys[2]).not.toBe(keys[0])
  })
})

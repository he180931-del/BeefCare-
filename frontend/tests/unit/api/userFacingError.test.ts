import { test } from 'vitest'
import assert from 'node:assert/strict'
import { BackendError } from '../../../src/shared/api/backendClient'
import { userFacingError } from '../../../src/shared/api/userFacingError'

test('maps transport failures and access/missing data', () => {
  assert.match(userFacingError(new BackendError(401)), /đăng nhập lại/)
  assert.match(userFacingError(new BackendError(403)), /không có quyền/)
  assert.match(userFacingError(new BackendError(404)), /Không tìm thấy dữ liệu/)
  assert.match(userFacingError(new BackendError(408)), /phản hồi quá lâu/)
  assert.match(userFacingError(new BackendError(504)), /phản hồi quá lâu/)
  assert.match(userFacingError(new BackendError(503)), /Máy chủ đang gặp sự cố/)
  assert.match(userFacingError(new Error('Failed to fetch')), /Không thể kết nối máy chủ/)
})

test('keeps technical and unknown failures behind the caller fallback', () => {
  assert.equal(userFacingError(new Error('error.http.418'), 'fallback'), 'fallback')
  assert.equal(userFacingError(new Error('unknown error'), 'fallback'), 'fallback')
  assert.equal(userFacingError(new Error('A safe message')), 'A safe message')
})

test('classifies generic validation failures without feature-specific copy', () => {
  for (const status of [400, 409, 422]) assert.equal(userFacingError(new BackendError(status)), 'Không thể lưu dữ liệu. Vui lòng kiểm tra lại thông tin.')
  assert.equal(userFacingError(new BackendError(422, { fieldErrors: [{ field: 'x', message: 'required' }] })), 'Không thể lưu dữ liệu. Vui lòng kiểm tra lại thông tin.')
  assert.equal(userFacingError(new BackendError(400, { violations: [{ propertyPath: 'x', message: 'invalid' }] })), 'Không thể lưu dữ liệu. Vui lòng kiểm tra lại thông tin.')
})

test('shows the localized server text of a domain error instead of the generic validation line', () => {
  const duplicateTag = new BackendError(422, { code: 'MSG-FE05-02', params: { ear_tag: 'qa-tag-201' }, message: 'Số thẻ tai qa-tag-201 đã được dùng cho một con bò đang nuôi khác trong trại.' })
  assert.equal(userFacingError(duplicateTag), 'Số thẻ tai qa-tag-201 đã được dùng cho một con bò đang nuôi khác trong trại.')
  const exitDate = new BackendError(422, { code: 'MSG-FE13-03', message: 'Ngày xuất phải nằm trong khoảng từ 2026-12-01 đến hôm nay.' })
  assert.equal(userFacingError(exitDate), 'Ngày xuất phải nằm trong khoảng từ 2026-12-01 đến hôm nay.')
  const stale = new BackendError(409, { code: 'MSG-COM-05', message: 'Bản ghi này đã bị thay đổi. Vui lòng tải lại và kiểm tra trước khi thử lại.' })
  assert.equal(userFacingError(stale), 'Bản ghi này đã bị thay đổi. Vui lòng tải lại và kiểm tra trước khi thử lại.')
})

test('falls back when a domain error carries no readable text', () => {
  assert.equal(userFacingError(new BackendError(409, { code: 'MSG-COM-05', message: 'error.concurrencyFailure' })), 'Không thể lưu dữ liệu. Vui lòng kiểm tra lại thông tin.')
  assert.equal(userFacingError(new BackendError(422, { code: 'MSG-FE99-01', message: 'MSG-FE99-01' })), 'Không thể lưu dữ liệu. Vui lòng kiểm tra lại thông tin.')
  assert.equal(userFacingError(new BackendError(422, { code: 'MSG-FE99-01' })), 'Không thể lưu dữ liệu. Vui lòng kiểm tra lại thông tin.')
})

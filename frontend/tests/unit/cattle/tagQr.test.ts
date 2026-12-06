import { describe, expect, it } from 'vitest'
import jsQR from 'jsqr'
import { QR_BORDER, QR_FORMAT_M_MASK0, tagQrModules } from '../../../src/features/cattle/domain/tagQr'

describe('cattle QR label encoding', () => {
  const fortyTwo = 'QR-' + 'A'.repeat(39)
  const fifty = 'QR-' + 'Aa_09-'.repeat(7) + '67890'
  it.each(['QR-5T8W-0142', fortyTwo, fortyTwo + 'B', fifty])(
    'encodes the complete tag %s and decodes it without cattle data',
    (tag) => {
      const modules = tagQrModules(tag)
      const cell = 5
      const side = (modules.length + 2 * QR_BORDER) * cell
      const pixels = new Uint8ClampedArray(side * side * 4).fill(255)
      for (const [y, row] of modules.entries()) {
        for (const [x, dark] of row.entries()) {
          if (!dark) continue
          for (let dy = 0; dy < cell; dy++) {
            for (let dx = 0; dx < cell; dx++) {
              const offset = (((y + QR_BORDER) * cell + dy) * side + (x + QR_BORDER) * cell + dx) * 4
              pixels.fill(0, offset, offset + 3)
            }
          }
        }
      }
      expect(jsQR(pixels, side, side)?.data).toBe(tag)
    },
  )

  it.each([['QR-5T8W-0142', 29], [fortyTwo, 29], [fortyTwo + 'B', 33], [fifty, 33]] as const)(
    'uses error-correction level M and the smallest version for %s',
    (tag, size) => {
      const modules = tagQrModules(tag)
      expect(modules).toHaveLength(size)
      // Read the format word back from the copy beside the top-left finder pattern.
      let format = 0
      const put = (i: number, dark: boolean) => { if (dark) format |= 1 << i }
      for (let i = 0; i < 6; i++) put(i, modules[i][8])
      put(6, modules[7][8])
      put(7, modules[8][8])
      put(8, modules[8][7])
      for (let i = 9; i < 15; i++) put(i, modules[8][14 - i])
      expect(format).toBe(QR_FORMAT_M_MASK0)
      expect((format ^ 0x5412) >>> 13).toBe(0) // EC bits 00 = level M after unmasking.
    },
  )

  it('rejects a tag longer than the level-M capacity', () => {
    expect(() => tagQrModules('A'.repeat(63))).toThrow(RangeError)
  })
})

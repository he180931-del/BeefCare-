import { describe, expect, it } from 'vitest'
import jsQR from 'jsqr'
import { QR_BORDER, QR_FORMAT_H_MASK0, tagQrModules } from '../../../src/features/cattle/domain/tagQr'

function render(modules: boolean[][], cell = 5): { pixels: Uint8ClampedArray; side: number } {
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
  return { pixels, side }
}

// Format word computed from the spec: 2 EC bits + 3 mask bits, BCH(15,5) with generator 0x537, XOR 0x5412.
function expectedFormat(ecBits: number, mask: number): number {
  const data = (ecBits << 3) | mask
  let rem = data << 10
  for (let bit = 14; bit >= 10; bit--) if ((rem >>> bit) & 1) rem ^= 0x537 << (bit - 10)
  return ((data << 10) | rem) ^ 0x5412
}

describe('cattle QR label encoding', () => {
  const tag = 'QR-5T8W-0142'
  const tags = {
    v2: 'A'.repeat(14),
    v3: 'B'.repeat(15),
    v3max: 'C'.repeat(24),
    v4: 'D'.repeat(25),
    v4max: 'E'.repeat(34),
    v5: 'F'.repeat(35),
    v5max: 'QR-' + 'Aa_09-'.repeat(6) + 'xy',
    v6: 'QR-' + 'Aa_09-'.repeat(7) + '67890',
    v6max: 'G'.repeat(58),
  }

  it.each([tag, ...Object.values(tags)])('encodes the complete tag %s and decodes it', (value) => {
    const { pixels, side } = render(tagQrModules(value))
    expect(jsQR(pixels, side, side)?.data).toBe(value)
  })

  it.each([
    [tag, 25], [tags.v2, 25], [tags.v3, 29], [tags.v3max, 29], [tags.v4, 33], [tags.v4max, 33],
    [tags.v5, 37], [tags.v5max, 37], [tags.v6, 41], [tags.v6max, 41],
  ] as const)('uses error-correction level H and the smallest version for %s', (value, size) => {
    const modules = tagQrModules(value)
    expect(modules).toHaveLength(size)
    // Read the format word back from both copies.
    let first = 0
    const put = (i: number, dark: boolean) => { if (dark) first |= 1 << i }
    for (let i = 0; i < 6; i++) put(i, modules[i][8])
    put(6, modules[7][8])
    put(7, modules[8][8])
    put(8, modules[8][7])
    for (let i = 9; i < 15; i++) put(i, modules[8][14 - i])
    let second = 0
    for (let i = 0; i < 8; i++) if (modules[8][size - 1 - i]) second |= 1 << i
    for (let i = 8; i < 15; i++) if (modules[size - 15 + i][8]) second |= 1 << i
    expect(QR_FORMAT_H_MASK0).toBe(expectedFormat(0b10, 0)) // EC bits 10 = level H.
    expect(first).toBe(QR_FORMAT_H_MASK0)
    expect(second).toBe(QR_FORMAT_H_MASK0)
  })

  it.each([tag, tags.v5max, tags.v6])('still decodes %s with a block of the data area wiped out', (value) => {
    const modules = tagQrModules(value)
    const size = modules.length
    // Blank a band of the data area right of the top-left finder (rows 9.., away from timing and
    // alignment patterns) that covers about 15% of the symbol; the same damage defeats the old level-M codes.
    const rows = Math.round(size * 0.2)
    const damaged = modules.map((row, y) => row.map((dark, x) => (x >= 9 && y >= 9 && y < 9 + rows ? false : dark)))
    expect(damaged.flat().filter((dark, i) => dark !== modules.flat()[i]).length).toBeGreaterThan(0)
    const { pixels, side: px } = render(damaged)
    expect(jsQR(pixels, px, px)?.data).toBe(value)
  })

  it('rejects a tag longer than the level-H capacity', () => {
    expect(() => tagQrModules('A'.repeat(59))).toThrow(RangeError)
  })
})

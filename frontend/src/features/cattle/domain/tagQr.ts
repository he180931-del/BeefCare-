// QR Model 2 at error-correction level H (about 30% of the symbol can be damaged and still be read).
// The encoder picks the smallest version that holds the tag in byte mode (ISO/IEC 18004, table 9):
//   version 2-H: 25×25 modules, 1 block of 16 data + 28 parity codewords, up to 14 bytes;
//   version 3-H: 29×29 modules, 2 blocks of 13 data + 22 parity codewords, up to 24 bytes;
//   version 4-H: 33×33 modules, 4 blocks of 9 data + 16 parity codewords, up to 34 bytes;
//   version 5-H: 37×37 modules, 2 blocks of 11 + 2 blocks of 12 data, 22 parity each, up to 44 bytes;
//   version 6-H: 41×41 modules, 4 blocks of 15 data + 28 parity codewords, up to 58 bytes.
// Version 6-H covers every valid cattle tag (at most 50 ASCII characters).
interface QrVersion { modules: number; dataBlocks: readonly number[]; parityPerBlock: number }
const VERSIONS: readonly QrVersion[] = [
  { modules: 25, dataBlocks: [16], parityPerBlock: 28 },
  { modules: 29, dataBlocks: [13, 13], parityPerBlock: 22 },
  { modules: 33, dataBlocks: [9, 9, 9, 9], parityPerBlock: 16 },
  { modules: 37, dataBlocks: [11, 11, 12, 12], parityPerBlock: 22 },
  { modules: 41, dataBlocks: [15, 15, 15, 15], parityPerBlock: 28 },
]
export const QR_BORDER = 4
// BCH-encoded format word for level H and mask pattern 0.
export const QR_FORMAT_H_MASK0 = 0x1689

function multiply(a: number, b: number): number {
  let result = 0
  while (b) {
    if (b & 1) result ^= a
    a = (a << 1) ^ (a & 0x80 ? 0x11d : 0)
    b >>>= 1
  }
  return result
}

const dataCodewords = (version: QrVersion) => version.dataBlocks.reduce((sum, size) => sum + size, 0)
const byteCapacity = (version: QrVersion) => Math.floor((dataCodewords(version) * 8 - 12) / 8)

function pickVersion(byteLength: number): QrVersion {
  const version = VERSIONS.find((candidate) => byteLength <= byteCapacity(candidate))
  if (!version) throw new RangeError('Mã thẻ quá dài để tạo QR.')
  return version
}

function parity(data: Uint8Array, count: number): Uint8Array {
  // Reed–Solomon generator with roots α^0 through α^(count-1) in GF(256).
  let generator = [1]
  for (let i = 0, root = 1; i < count; i++, root = multiply(root, 2)) {
    const next = new Array<number>(generator.length + 1).fill(0)
    for (let j = 0; j < generator.length; j++) {
      next[j] ^= generator[j]
      next[j + 1] ^= multiply(generator[j], root)
    }
    generator = next
  }
  const remainder = new Uint8Array(data.length + count)
  remainder.set(data)
  for (let i = 0; i < data.length; i++) {
    const lead = remainder[i]
    for (let j = 1; j < generator.length; j++) remainder[i + j] ^= multiply(generator[j], lead)
  }
  return remainder.subarray(data.length)
}

function codewords(bytes: Uint8Array, version: QrVersion): Uint8Array {
  const dataWords = dataCodewords(version)
  const bits: number[] = []
  const append = (value: number, count: number) => {
    for (let bit = count - 1; bit >= 0; bit--) bits.push((value >>> bit) & 1)
  }
  append(4, 4) // Byte mode
  append(bytes.length, 8)
  for (const byte of bytes) append(byte, 8)
  append(0, Math.min(4, dataWords * 8 - bits.length)) // Terminator also aligns this byte-mode payload.

  const data = new Uint8Array(dataWords)
  for (let i = 0; i < bits.length; i++) data[i >>> 3] |= bits[i] << (7 - (i & 7))
  for (let i = bits.length / 8, pad = 0; i < dataWords; i++, pad++) data[i] = pad % 2 ? 0x11 : 0xec

  // Split into blocks (shorter blocks first), then interleave data codewords followed by parity codewords.
  let start = 0
  const blocks = version.dataBlocks.map((size) => data.subarray(start, (start += size)))
  const parities = blocks.map((block) => parity(block, version.parityPerBlock))
  const words = new Uint8Array(dataWords + blocks.length * version.parityPerBlock)
  let index = 0
  for (let i = 0; i < Math.max(...version.dataBlocks); i++) {
    for (const block of blocks) if (i < block.length) words[index++] = block[i]
  }
  for (let i = 0; i < version.parityPerBlock; i++) for (const block of parities) words[index++] = block[i]
  return words
}

export function tagQrModules(tag: string): boolean[][] {
  const bytes = new TextEncoder().encode(tag)
  const version = pickVersion(bytes.length)
  const MODULES = version.modules
  const grid: Array<Array<boolean | null>> = Array.from({ length: MODULES }, () => Array(MODULES).fill(null))
  const set = (x: number, y: number, dark: boolean) => { grid[y][x] = dark }
  for (const [cx, cy] of [[3, 3], [MODULES - 4, 3], [3, MODULES - 4]]) {
    for (let y = -4; y <= 4; y++) {
      for (let x = -4; x <= 4; x++) {
        if (cx + x < 0 || cy + y < 0 || cx + x >= MODULES || cy + y >= MODULES) continue
        const ring = Math.max(Math.abs(x), Math.abs(y))
        set(cx + x, cy + y, ring !== 2 && ring !== 4)
      }
    }
  }
  for (let i = 8; i < MODULES - 8; i++) {
    set(6, i, i % 2 === 0)
    set(i, 6, i % 2 === 0)
  }
  // Versions 2–6 have one alignment pattern centred 7 modules from the bottom-right corner.
  for (let y = -2; y <= 2; y++) {
    for (let x = -2; x <= 2; x++) set(MODULES - 7 + x, MODULES - 7 + y, Math.max(Math.abs(x), Math.abs(y)) !== 1)
  }

  const formatBit = (i: number) => ((QR_FORMAT_H_MASK0 >>> i) & 1) === 1
  for (let i = 0; i < 6; i++) set(8, i, formatBit(i))
  set(8, 7, formatBit(6))
  set(8, 8, formatBit(7))
  set(7, 8, formatBit(8))
  for (let i = 9; i < 15; i++) set(14 - i, 8, formatBit(i))
  for (let i = 0; i < 8; i++) set(MODULES - 1 - i, 8, formatBit(i))
  for (let i = 8; i < 15; i++) set(8, MODULES - 15 + i, formatBit(i))
  set(8, MODULES - 8, true)

  const words = codewords(bytes, version)
  let bit = 0
  for (let right = MODULES - 1, upwards = true; right > 0; right -= 2, upwards = !upwards) {
    if (right === 6) right = 5 // Skip the vertical timing pattern.
    for (let row = 0; row < MODULES; row++) {
      const y = upwards ? MODULES - 1 - row : row
      for (const x of [right, right - 1]) {
        if (grid[y][x] !== null) continue
        const dark = ((words[bit >>> 3] ?? 0) >>> (7 - (bit & 7)) & 1) === 1
        set(x, y, dark !== ((x + y) % 2 === 0))
        bit++
      }
    }
  }
  return grid.map((row) => row.map(Boolean))
}

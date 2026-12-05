// Sinh frontend/src/features/farm-workspace/constants/wardsByProvince.ts từ dữ liệu hành chính 2 cấp (từ 01/07/2025).
// Chạy lại khi Nhà nước điều chỉnh đơn vị hành chính:  node scripts/generate-vn-wards.mjs [đường-dẫn-json-đã-tải]
// Nguồn: https://provinces.open-api.vn/api/v2/?depth=2  (34 tỉnh/thành, 3.321 xã/phường/đặc khu).
import { readFileSync, writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

const SOURCE = 'https://provinces.open-api.vn/api/v2/?depth=2'
const OUT = fileURLToPath(new URL('../src/features/farm-workspace/constants/wardsByProvince.ts', import.meta.url))
// Tên tỉnh trong PROVINCES (constants/provinces.ts) bỏ tiền tố "Tỉnh/Thành phố"; riêng TP.HCM giữ dạng viết tắt đã chốt.
const provinceName = (name) => {
  const short = name.replace(/^(Thành phố|Tỉnh)\s+/, '')
  return short === 'Hồ Chí Minh' ? 'TP. Hồ Chí Minh' : short
}

const raw = process.argv[2] ? readFileSync(process.argv[2], 'utf8') : await (await fetch(SOURCE)).text()
const data = JSON.parse(raw)
if (data.length !== 34) throw new Error(`Cần 34 tỉnh/thành, nhận ${data.length}`)

const byProvince = {}
for (const province of data) {
  // Nguồn có một bản ghi viết thường tiền tố ("xã Bắc Sơn"): chuẩn hóa chữ đầu để đồng nhất và đếm đúng theo loại.
  const wards = province.wards.map((ward) => ward.name.trim().replace(/^./u, (first) => first.toLocaleUpperCase('vi'))).sort((a, b) => a.localeCompare(b, 'vi'))
  if (new Set(wards).size !== wards.length) throw new Error(`Trùng tên xã/phường trong ${province.name}`)
  byProvince[provinceName(province.name)] = wards
}

const body = Object.entries(byProvince)
  .map(([province, wards]) => `  ${JSON.stringify(province)}: [\n${wards.map((ward) => `    ${JSON.stringify(ward)},`).join('\n')}\n  ],`)
  .join('\n')
writeFileSync(OUT, `// TỆP SINH TỰ ĐỘNG bởi scripts/generate-vn-wards.mjs — không sửa tay.
// Xã/phường/đặc khu của 34 tỉnh/thành sau sắp xếp đơn vị hành chính 2025 (không còn cấp huyện). Nguồn: ${SOURCE}
/** Tỉnh/thành (đúng tên trong PROVINCES) → xã/phường/đặc khu thuộc tỉnh đó, kèm tiền tố "Phường/Xã/Đặc khu", xếp A–Z. */
export const WARDS_BY_PROVINCE: Readonly<Record<string, readonly string[]>> = {
${body}
}
`)
console.log(`Đã ghi ${OUT}: ${Object.keys(byProvince).length} tỉnh/thành, ${Object.values(byProvince).flat().length} xã/phường`)

import { Field, SuggestInput } from '../../../shared/ui'
import { useWardsByProvince } from '../hooks/useWardsByProvince'
import { FieldError } from './WorkspaceUi'

interface Props {
  /** Tiền tố id: `${idPrefix}-province` và `${idPrefix}-commune`. */
  idPrefix: string
  provinces: readonly string[]
  province: string
  commune: string
  errors: { province?: string; commune?: string }
  onProvinceChange: (province: string) => void
  onCommuneChange: (commune: string) => void
  /** Class của ô nhập; SCR-10 và SCR-11 dùng hai kiểu ô khác nhau. */
  inputClassName: string
}

/**
 * Cặp Tỉnh/Thành + Xã/Phường của SCR-10 / SCR-11: gõ để tìm, chỉ chọn từ gợi ý (chữ gõ tay không được lưu). Tỉnh lấy từ
 * danh sách 34 tỉnh/thành; xã/phường lấy theo tỉnh đã chọn nên phải chọn tỉnh trước.
 */
export function ProvinceWardFields({ idPrefix, provinces, province, commune, errors, onProvinceChange, onCommuneChange, inputClassName }: Props) {
  const { wardsOf } = useWardsByProvince()
  // Đổi sang tỉnh khác thì xã/phường đang chọn không còn thuộc tỉnh mới → xóa; xã vẫn thuộc tỉnh mới thì giữ.
  const changeProvince = (next: string) => {
    onProvinceChange(next)
    if (commune && !wardsOf(next).includes(commune)) onCommuneChange('')
  }
  const wards = wardsOf(province)
  return (
    <>
      <Field label="Tỉnh/Thành *" id={`${idPrefix}-province`}>
        <SuggestInput
          id={`${idPrefix}-province`} chevron className={inputClassName} aria-invalid={errors.province ? true : undefined}
          placeholder="Chọn tỉnh/thành" options={provinces} value={province} onChange={changeProvince}
          emptyText="Không có tỉnh/thành này trong danh sách"
        />
        <FieldError>{errors.province}</FieldError>
      </Field>
      <Field label="Xã/Phường *" id={`${idPrefix}-commune`}>
        <SuggestInput
          id={`${idPrefix}-commune`} chevron className={inputClassName} aria-invalid={errors.commune ? true : undefined}
          placeholder="Chọn xã/phường" options={wards} value={commune} onChange={onCommuneChange}
          emptyText="Không có xã/phường này thuộc tỉnh đã chọn"
          noOptionsText={province.trim() ? undefined : 'Chọn tỉnh/thành trước để có gợi ý xã/phường'}
        />
        <FieldError>{errors.commune}</FieldError>
      </Field>
    </>
  )
}

import type { GrowthBasis, GrowthHerdStatus, GrowthMethod } from '../types'

export const METHOD_LABEL: Record<GrowthMethod, string> = { SCALE: 'Cân điện tử', TAPE: 'Thước dây', ESTIMATE: 'Ước tính khác' }
export const BASIS_LABEL: Record<GrowthBasis, string> = { MEASURED: 'thực tế', ESTIMATED: 'ước tính' }
/** D92: nhãn của bản ghi cân do phiếu nhập sinh ra. */
export const ENTRY_WEIGHING_LABEL = 'Cân lúc nhập'
/** MSG-FE08-07 (D92). */
export const ENTRY_WEIGHING_LOCKED = 'Cân lúc nhập chỉ sửa hoặc xóa được qua phiếu nhập.'
export const STATUS_LABEL: Record<GrowthHerdStatus, string> = { OVERDUE: 'Quá hạn cân', LOW_ADG: 'ADG thấp', LOW_BCS: 'BCS thấp', NORMAL: 'Bình thường' }

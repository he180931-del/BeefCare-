import { useMemo, useState } from 'react'
import {
  activateTableRow,
  activateTableRowByKey,
  Badge,
  Button,
  Checkbox,
  ErrorBlock,
  Icon,
  interactiveRowClass,
  LoadingBlock,
  Modal,
  ModalButton,
  ModalFooter,
  Note,
  Pagination,
  SearchInput,
  Select,
  Table,
  Td,
  Th,
} from '../../../shared/ui'
import { userFacingError } from '../../../shared/api/userFacingError'
import { useVaccinationTargetPreview } from '../hooks/useVaccinationUseCase'
import type { HerdGroup, LifeStage, ScheduleTarget, VaccCattle, VaccinationOptions } from '../types'

const ALL_ACTIVE_TARGET: ScheduleTarget = { penCodes: [], herdGroups: [], lifeStages: [], excluded: [], added: [] }
const PAGE_SIZE = 8

interface Props {
  options: VaccinationOptions
  existingCodes: ReadonlySet<string>
  onAdd: (cattle: VaccCattle[]) => void
  onClose: () => void
}

/** Popup chọn bò đang nuôi từ trại để thêm vào nhóm áp dụng của lịch tiêm (SCR-32). */
export default function AddScheduleCattleModal({ options, existingCodes, onAdd, onClose }: Props) {
  const { data, loading, error, refetch } = useVaccinationTargetPreview(ALL_ACTIVE_TARGET)
  const [query, setQuery] = useState('')
  const [penCode, setPenCode] = useState('')
  const [herdGroup, setHerdGroup] = useState<HerdGroup | ''>('')
  const [lifeStage, setLifeStage] = useState<LifeStage | ''>('')
  const [selected, setSelected] = useState<Set<string>>(() => new Set())
  const [page, setPage] = useState(1)

  const herd = data ?? []
  const groupLabels = useMemo(() => new Map(options.herdGroups.map((g) => [g.value, g.label])), [options.herdGroups])
  const stageLabels = useMemo(() => new Map(options.lifeStages.map((s) => [s.value, s.label])), [options.lifeStages])

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase()
    const matches = herd.filter((c) => {
      if (penCode && c.penCode !== penCode) return false
      if (herdGroup && c.herdGroup !== herdGroup) return false
      if (lifeStage && c.lifeStage !== lifeStage) return false
      if (q && ![c.code, c.name, c.breed, c.penName].some((v) => v?.toLowerCase().includes(q))) return false
      return true
    })
    // Bò chưa có trong lịch xếp lên đầu để dễ chọn; bò đã có trong lịch hiện sau với nhãn rõ ràng.
    return [...matches].sort((a, b) => Number(existingCodes.has(a.code)) - Number(existingCodes.has(b.code)))
  }, [herd, query, penCode, herdGroup, lifeStage, existingCodes])

  const available = useMemo(() => filtered.filter((c) => !existingCodes.has(c.code)), [filtered, existingCodes])
  const totalAvailableInFarm = useMemo(() => herd.filter((c) => !existingCodes.has(c.code)).length, [herd, existingCodes])
  const pageCount = Math.max(1, Math.ceil(filtered.length / PAGE_SIZE))
  const currentPage = Math.min(page, pageCount)
  const rows = filtered.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE)
  const first = filtered.length === 0 ? 0 : (currentPage - 1) * PAGE_SIZE + 1

  const allAvailableSelected = available.length > 0 && available.every((c) => selected.has(c.code))

  const toggle = (code: string) => {
    if (existingCodes.has(code)) return
    setSelected((prev) => {
      const next = new Set(prev)
      if (next.has(code)) next.delete(code)
      else next.add(code)
      return next
    })
  }

  const toggleAllAvailable = () => {
    setSelected((prev) => {
      const next = new Set(prev)
      if (allAvailableSelected) available.forEach((c) => next.delete(c.code))
      else available.forEach((c) => next.add(c.code))
      return next
    })
  }

  const confirm = () => {
    const picked = herd.filter((c) => selected.has(c.code) && !existingCodes.has(c.code))
    if (picked.length > 0) onAdd(picked)
  }

  const footer = (
    <div className="flex min-w-0 flex-wrap items-center justify-between gap-3">
      <div className="flex items-center gap-3 text-[13px] font-semibold text-brand">
        <span>Đã chọn {selected.size} con</span>
        {selected.size > 0 && (
          <Button variant="link" size="sm" onClick={() => setSelected(new Set())}>
            Bỏ chọn
          </Button>
        )}
      </div>
      <ModalFooter>
        <ModalButton onClick={onClose}>Hủy</ModalButton>
        <ModalButton variant="primary" disabled={selected.size === 0} onClick={confirm}>
          <Icon name="circle-plus" />
          {selected.size > 0 ? `Thêm ${selected.size} con` : 'Thêm bò'}
        </ModalButton>
      </ModalFooter>
    </div>
  )

  return (
    <Modal
      width={820}
      title="Chọn bò thêm vào lịch tiêm"
      sub="Chọn một hoặc nhiều bò đang nuôi trong trại để đưa vào nhóm áp dụng."
      onClose={onClose}
      footer={footer}
    >
      {loading && !data ? (
        <LoadingBlock />
      ) : error || !data ? (
        <ErrorBlock message={userFacingError(error, 'Không tải được danh sách đàn bò của trại.')} onRetry={refetch} />
      ) : (
        <>
          <div className="grid gap-2.5 sm:grid-cols-2 lg:grid-cols-4">
            <SearchInput
              aria-label="Tìm mã bò, tên bò"
              placeholder="Tìm mã bò, tên bò…"
              value={query}
              onChange={(e) => { setQuery(e.target.value); setPage(1) }}
            />
            <Select
              aria-label="Lọc theo chuồng"
              value={penCode}
              onChange={(e) => { setPenCode(e.target.value); setPage(1) }}
            >
              <option value="">Chuồng: Tất cả</option>
              {options.pens.map((p) => <option key={p.code} value={p.code}>{p.label}</option>)}
            </Select>
            <Select
              aria-label="Lọc theo nhóm đàn"
              value={herdGroup}
              onChange={(e) => { setHerdGroup(e.target.value as HerdGroup | ''); setPage(1) }}
            >
              <option value="">Nhóm đàn: Tất cả</option>
              {options.herdGroups.map((g) => <option key={g.value} value={g.value}>{g.label}</option>)}
            </Select>
            <Select
              aria-label="Lọc theo giai đoạn"
              value={lifeStage}
              onChange={(e) => { setLifeStage(e.target.value as LifeStage | ''); setPage(1) }}
            >
              <option value="">Giai đoạn: Tất cả</option>
              {options.lifeStages.map((s) => <option key={s.value} value={s.value}>{s.label}</option>)}
            </Select>
          </div>

          {herd.length > 0 && totalAvailableInFarm === 0 && (
            <Note tone="info">Tất cả bò đang nuôi trong trại đã nằm trong nhóm áp dụng của lịch này.</Note>
          )}

          <Table stack={false}>
            <thead>
              <tr>
                <Th className="w-8">
                  <Checkbox
                    aria-label="Chọn tất cả bò khả dụng đang lọc"
                    checked={allAvailableSelected}
                    disabled={available.length === 0}
                    onChange={toggleAllAvailable}
                  />
                </Th>
                <Th>Bò</Th>
                <Th>Chuồng</Th>
                <Th>Nhóm đàn</Th>
                <Th>Giai đoạn</Th>
                <Th>Trạng thái</Th>
              </tr>
            </thead>
            <tbody>
              {rows.map((c) => {
                const alreadyIn = existingCodes.has(c.code)
                const isSelected = selected.has(c.code)
                return (
                  <tr
                    key={c.code}
                    tabIndex={alreadyIn ? undefined : 0}
                    className={alreadyIn ? 'bg-page/60 text-muted' : `${interactiveRowClass} ${isSelected ? 'bg-page' : ''}`}
                    onClick={alreadyIn ? undefined : (event) => activateTableRow(event, () => toggle(c.code))}
                    onKeyDown={alreadyIn ? undefined : (event) => activateTableRowByKey(event, () => toggle(c.code))}
                  >
                    <Td onClick={(e) => e.stopPropagation()}>
                      <Checkbox
                        aria-label={`Chọn ${c.code}`}
                        checked={alreadyIn || isSelected}
                        disabled={alreadyIn}
                        onChange={() => toggle(c.code)}
                      />
                    </Td>
                    <Td>
                      <span className="font-medium text-ink">{c.name ? `${c.code} “${c.name}”` : c.code}</span>
                      <span className="block text-[11px] text-muted">{[c.breed, c.sex].filter(Boolean).join(' · ')}</span>
                    </Td>
                    <Td>{c.penName || '—'}</Td>
                    <Td>{groupLabels.get(c.herdGroup) ?? c.herdGroup}</Td>
                    <Td>{stageLabels.get(c.lifeStage) ?? c.lifeStage}</Td>
                    <Td>
                      {alreadyIn ? (
                        <Badge tone="ok">Đã có trong lịch</Badge>
                      ) : isSelected ? (
                        <Badge tone="info">Đã chọn</Badge>
                      ) : (
                        '—'
                      )}
                    </Td>
                  </tr>
                )
              })}
              {rows.length === 0 && (
                <tr>
                  <Td colSpan={6} className="py-6 text-center text-muted">
                    Không có bò đang nuôi nào phù hợp với bộ lọc.
                  </Td>
                </tr>
              )}
            </tbody>
          </Table>

          {filtered.length > PAGE_SIZE && (
            <Pagination
              page={currentPage}
              pageCount={pageCount}
              onChange={setPage}
              summary={`Hiển thị ${first}–${first + rows.length - 1} / ${filtered.length} bò`}
            />
          )}
        </>
      )}
    </Modal>
  )
}

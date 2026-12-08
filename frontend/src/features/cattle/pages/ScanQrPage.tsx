import { useCallback, useEffect, useRef, useState } from 'react'
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import Layout from '../../../app/layouts/FarmPlatformLayout'
import TechnicianLayout from '../../../app/layouts/TechnicianLayout'
import { Button, Icon, inputCls, Note, PageHeader, Panel, QrCamera } from '../../../shared/ui'
import { cattleError } from '../api/cattleError'
import { enterFarm } from '../../farm-workspace'
import { scanCode, scanSampleNotice, type ScanOutcome } from '../api/scanApi'
import { Chip, chipIcon } from '../components/parts'
import { scanImage } from '../domain/scanImage'
import { useSession } from '../../../app/session/sessionContext'
import { useIsMobileViewport } from '../../../shared/hooks/useIsMobileViewport'

type Phase = { kind: 'idle' } | { kind: 'busy' } | ScanOutcome

const REJECTED: Record<string, string> = {
  'MSG-FE05-09': 'Mã này không phải thẻ bò của trại bạn được truy cập.',
  'MSG-FE05-10': 'Thẻ này thuộc một con bê đang chờ đăng ký. Có thể đăng ký bằng phiếu nhập bê sinh tại trại.',
}

const cattlePath = (code: string, technician: boolean) => `${technician ? '/kt/dan-bo' : '/cattle'}/${encodeURIComponent(code)}`

export default function ScanQrPage() {
  const nav = useNavigate()
  const isKtPath = useLocation().pathname.startsWith('/kt')
  const session = useSession()
  const isMobile = useIsMobileViewport()
  const useMobileShell = isKtPath || (session?.role === 'TECHNICIAN' && isMobile)
  const farms = session?.farms
  const [code, setCode] = useState('')
  const [phase, setPhase] = useState<Phase>({ kind: 'idle' })
  const [camera, setCamera] = useState(false)
  const [switching, setSwitching] = useState(false)
  const [error, setError] = useState('')
  const fileInput = useRef<HTMLInputElement>(null)
  const busy = useRef(false)
  const [params, setParams] = useSearchParams()
  const resumeCode = useRef(params.get('code'))

  const lookup = useCallback(async (read: () => string | null | Promise<string | null>, resume = false) => {
    if (busy.current) return
    busy.current = true
    setCamera(false)
    setError('')
    setPhase({ kind: 'busy' })
    try {
      const value = (await read())?.trim()
      if (!value) {
        setPhase({ kind: 'idle' })
        setError('Không tìm thấy mã QR trong ảnh. Vui lòng chọn ảnh rõ hơn.')
        return
      }
      setCode(value)
      const result = await scanCode(value)
      setPhase(result ?? { kind: 'idle' })
      if (resume && result?.kind === 'found' && !result.replaced) {
        nav(cattlePath(result.cow.code, isKtPath), { replace: true })
      }
    } catch (failure) {
      setPhase({ kind: 'idle' })
      setError(cattleError(failure, 'Không tra được mã bò. Vui lòng thử lại.'))
    } finally {
      busy.current = false
    }
  }, [isKtPath, nav])

  useEffect(() => {
    const value = resumeCode.current
    if (!value) return
    resumeCode.current = null
    setParams((current) => {
      const next = new URLSearchParams(current)
      next.delete('code')
      return next
    }, { replace: true })
    void lookup(() => value, true)
  }, [lookup, setParams])

  const switchFarm = async () => {
    if (phase.kind !== 'otherFarm' || phase.farmId == null || switching) return
    setSwitching(true)
    setError('')
    try {
      const failure = await enterFarm(phase.farmId, (role) => {
        const target = role === 'TECHNICIAN' ? '/kt/quet-qr' : '/quet-qr'
        return `${target}?${new URLSearchParams({ code })}`
      })
      if (failure) setError(failure)
    } catch (failure) {
      setError(cattleError(failure, 'Không chuyển được trại. Vui lòng thử lại.'))
    } finally {
      setSwitching(false)
    }
  }
  const reset = () => { setCode(''); setPhase({ kind: 'idle' }); setError('') }
  const loading = phase.kind === 'busy' || switching

  const controls = (
    <>
      {scanSampleNotice && <Note tone="warn">{scanSampleNotice}</Note>}
      {camera && <QrCamera onCode={(value) => void lookup(() => value)} />}
      <div className={useMobileShell ? 'grid grid-cols-2 gap-2' : 'flex flex-wrap gap-2'}>
        <Button type="button" size="bento" disabled={loading} onClick={() => { setError(''); setCamera(!camera) }}><Icon name="scan" />{camera ? 'Tắt camera' : 'Bật camera'}</Button>
        <Button type="button" size="bento" disabled={loading} onClick={() => fileInput.current?.click()}><Icon name="upload" />Quét từ ảnh</Button>
        <input ref={fileInput} type="file" className="sr-only" tabIndex={-1} aria-label="Chọn ảnh chứa mã QR" accept="image/png,image/jpeg,image/webp,image/gif" onChange={(e) => {
          const file = e.currentTarget.files?.[0]
          e.currentTarget.value = ''
          if (file) void lookup(() => scanImage(file))
        }} />
      </div>
      <form className="flex gap-2" onSubmit={(e) => { e.preventDefault(); if (code.trim()) void lookup(() => code) }}>
        <input className={`${inputCls} min-w-0 flex-1`} aria-label="Nhập mã thủ công" placeholder="Mã bò, số tai hoặc mã thẻ QR" maxLength={500} disabled={loading} value={code} onChange={(e) => {
          setCode(e.target.value)
          setPhase({ kind: 'idle' })
          setError('')
        }} />
        <Button type="submit" variant="primary" size="bento" disabled={loading || !code.trim()}>Tra cứu</Button>
      </form>
      {phase.kind === 'busy' && <p className="m-0 text-xs text-muted">Đang tra cứu…</p>}
      {error && <p role="alert" className="m-0 rounded-xl bg-err-bg p-3 text-xs text-err-fg">{error}</p>}
      {phase.kind === 'rejected' && <p role="alert" className="m-0 rounded-xl bg-err-bg p-3 text-xs text-err-fg">{REJECTED[phase.code]}</p>}
      {phase.kind === 'otherFarm' && (
        <div role="alert" className="flex flex-col gap-2 rounded-xl bg-warn-bg p-3 text-xs text-warn-fg">
          <span>{`Bò này thuộc ${farms?.find((farm) => farm.id === phase.farmId)?.name || 'một trại khác của bạn'}. Chuyển sang trại đó để mở?`}</span>
          <div className="flex gap-2">
            {phase.farmId != null && <Button small variant="primary" disabled={switching} onClick={() => void switchFarm()}>Chuyển trại và mở hồ sơ</Button>}
            <Button small disabled={switching} onClick={reset}>Hủy</Button>
          </div>
        </div>
      )}
    </>
  )
  const foundCard = phase.kind === 'found' ? <Found outcome={phase} onOpen={(c) => nav(cattlePath(c, isKtPath))} onReset={reset} /> : null

  return useMobileShell
    ? (
      <TechnicianLayout title="Quét thẻ tai QR" back>
        <div className="mx-auto flex w-full max-w-[430px] flex-col gap-3 leading-[normal]">
          {controls}
          {foundCard}
        </div>
      </TechnicianLayout>
    )
    : (
      <Layout title="Quét QR">
        <div className="flex flex-col gap-5 leading-[normal]">
          <PageHeader title="Quét thẻ tai QR" sub="Quét bằng camera, tải ảnh chứa mã QR hoặc nhập mã thủ công để mở nhanh hồ sơ bò." />
          <div className="grid grid-cols-1 items-start gap-4 @min-[768px]:grid-cols-12 @min-[1024px]:gap-6">
            <Panel title="Quét hoặc nhập mã" className="@min-[768px]:col-span-7">
              {controls}
            </Panel>
            <div className="min-w-0 @min-[768px]:col-span-5">
              {foundCard ?? (
                <Panel title="Kết quả tra cứu" sub="Thông tin nhận diện bò sẽ hiển thị tại đây sau khi quét hoặc tra mã.">
                  <p className="m-0 text-xs text-muted">Hỗ trợ mã hiển thị (ví dụ BC-000001), số thẻ tai hoặc mã thẻ QR đã cấp cho bò trong trại.</p>
                </Panel>
              )}
            </div>
          </div>
        </div>
      </Layout>
    )
}

function Found({ outcome, onOpen, onReset }: { outcome: Extract<ScanOutcome, { kind: 'found' }>; onOpen: (code: string) => void; onReset: () => void }) {
  const { cow, replaced } = outcome
  const active = cow.status === 'ACTIVE'
  return (
    // Bento (Figma Tab 16/18 ⑤b): thẻ kết quả bo 16 px, nút chạm cao 44 px.
    <div className="flex flex-col gap-2.5 rounded-2xl border border-field bg-white p-4">
      <div className="text-[11px] font-semibold text-brand">Đã nhận diện</div>
      <div className="text-base font-semibold text-ink-strong">{cow.code}{cow.name ? ` · “${cow.name}”` : ''}</div>
      <div className="text-xs text-muted">{[cow.tag ? `Số tai ${cow.tag}` : 'Gắn tai sau', cow.breed, cow.sex, cow.ageLong, cow.barn && `Chuồng ${cow.barn}`].filter(Boolean).join(' · ')}</div>
      <div className="flex flex-wrap gap-1.5">
        {active ? <Chip tone="ok" icon="circle-check">Đang nuôi</Chip> : <Chip tone={cow.status === 'VOIDED' ? 'err' : 'grey'}>{cow.status === 'VOIDED' ? 'Nhập nhầm – đã hủy' : cow.exitStatusLabel ?? (cow.status === 'EXIT_PENDING' ? 'Chờ xuất đàn' : 'Đã xuất đàn')}</Chip>}
        {active && cow.health && <Chip tone={cow.health.tone} icon={chipIcon(cow.health.label)}>{cow.health.label}</Chip>}
        {active && cow.repro && <Chip tone={cow.repro.tone} icon={chipIcon(cow.repro.label)}>{cow.repro.label}</Chip>}
      </div>
      {replaced && (
        <p className="m-0 text-xs text-warn-fg">
          {`Thẻ này đã được thay${replaced.date ? ` ngày ${replaced.date}` : ''}.${replaced.currentTag ? ` Thẻ hiện tại của ${cow.code} là ${replaced.currentTag}.` : ''}`}
        </p>
      )}
      {cow.status === 'EXITED' && <p className="m-0 text-xs text-muted">Bò đã xuất đàn: hồ sơ chỉ xem, không thêm được sự kiện.</p>}
      <Button variant="primary" size="bento" block onClick={() => onOpen(cow.code)}>Mở hồ sơ</Button>
      <Button size="bento" block onClick={onReset}><Icon name="scan" />Quét lại</Button>
    </div>
  )
}

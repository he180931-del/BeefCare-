import { useEffect, useState } from 'react'

type WardsByProvince = Readonly<Record<string, readonly string[]>>
const NONE: readonly string[] = []

// Danh mục ~3.300 xã/phường nặng ~80 KB: tải khi màn hình cần (một lần cho cả phiên), không nằm trong bundle chính.
let pending: Promise<WardsByProvince> | null = null
const loadWards = () => (pending ??= import('../constants/wardsByProvince').then((module) => module.WARDS_BY_PROVINCE))

/** `wardsOf(tỉnh)` trả xã/phường của tỉnh đó; rỗng cho tới khi danh mục tải xong hoặc khi tỉnh không có trong danh sách. */
export function useWardsByProvince() {
  const [all, setAll] = useState<WardsByProvince | null>(null)
  useEffect(() => {
    let alive = true
    loadWards().then((wards) => { if (alive) setAll(wards) }, () => { pending = null })
    return () => { alive = false }
  }, [])
  return { wardsOf: (province: string): readonly string[] => all?.[province.trim()] ?? NONE }
}

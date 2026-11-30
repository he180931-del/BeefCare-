import type { EntryCalf, HerdEntry } from '../types'
import type { Pen } from '../../pen-management'
import { useQuery } from '../../../shared/hooks/useQuery'
import { getEntryDraftState, getEntryLifeStageAges, herdEntryApi, listEntryBreeds, listEntryPens, listEntryPurposes, listEntrySellers, listEntryVaccines, listPendingEntryCalves, newEntryDefaults } from '../api'

export function useEntryNewQueries({ draftId, editingIndex, isBuy }: { draftId?: string; editingIndex?: number; isBuy?: boolean }) {
  const { data } = useQuery<HerdEntry[]>(() => herdEntryApi.list(), [])
  const { data: detailedDraft, error: draftError } = useQuery<HerdEntry | null>(() => draftId ? herdEntryApi.get(draftId) : Promise.resolve(null), [draftId])
  const { data: canonicalPens } = useQuery<Pen[]>(() => listEntryPens(), [])
  const { data: pendingCalves } = useQuery<EntryCalf[]>(() => listPendingEntryCalves(), [])
  const { data: sellers } = useQuery(() => listEntrySellers(), [])
  const { data: vaccines } = useQuery(() => editingIndex != null && editingIndex >= 0 ? listEntryVaccines() : Promise.resolve([]), [editingIndex])
  const { data: breeds } = useQuery(() => (editingIndex != null && editingIndex >= 0 || !isBuy) ? listEntryBreeds() : Promise.resolve([]), [editingIndex, isBuy])
  return { data, detailedDraft, draftError, canonicalPens, pendingCalves, sellers, vaccines, breeds, getEntryDraftState, newEntryDefaults }
}

export function useEntryCatalogues({ editingIndex, isBuy, entryDate }: { editingIndex: number; isBuy: boolean; entryDate: string }) {
  const { data: vaccines } = useQuery(() => editingIndex >= 0 ? listEntryVaccines() : Promise.resolve([]), [editingIndex])
  const { data: breeds } = useQuery(() => (editingIndex >= 0 || !isBuy) ? listEntryBreeds() : Promise.resolve([]), [editingIndex, isBuy])
  // Purchase popup and the farm-born calf table both choose from the farm's ACTIVE production purposes.
  const { data: purposes } = useQuery(() => (editingIndex >= 0 || !isBuy) ? listEntryPurposes() : Promise.resolve([]), [editingIndex, isBuy])
  // Stage ages of the parameter version effective on the entry date (FE-18 "Giai đoạn sống"); null while loading or failed.
  const { data: stageAges, error: stageAgesError } = useQuery(() => editingIndex >= 0 && entryDate ? getEntryLifeStageAges(entryDate) : Promise.resolve(null), [editingIndex, entryDate])
  // null is loading/failed backend data; undefined is the explicit legacy demo boundary.
  return { vaccines, breeds, purposes: purposes === null ? [] : purposes, stageAges, stageAgesError }
}

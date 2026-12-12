import type { KeyboardEvent } from 'react'

/** Điều hướng các mục `[role="menuitem"]` trong menu thả xuống bằng ArrowUp / ArrowDown / Home / End. */
export function handleMenuArrowKey(event: KeyboardEvent<HTMLElement>) {
  if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) return
  const items = Array.from(event.currentTarget.querySelectorAll<HTMLElement>('[role="menuitem"]:not([disabled])'))
  if (!items.length) return
  event.preventDefault()
  const index = items.indexOf(document.activeElement as HTMLElement)
  if (event.key === 'Home') items[0].focus()
  else if (event.key === 'End') items[items.length - 1].focus()
  else if (event.key === 'ArrowDown') items[(index + 1) % items.length].focus()
  else items[(index - 1 + items.length) % items.length].focus()
}

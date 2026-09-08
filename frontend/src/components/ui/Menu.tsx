import { useEffect, useRef, useState, type ReactNode } from 'react'
import styles from './Menu.module.css'

export interface MenuItemDef {
  key: string
  label: string
  onSelect: () => void
  tone?: 'default' | 'danger'
  disabled?: boolean
}

/**
 * A generic trigger + popover menu -- click (or Enter/Space) the trigger to open, Escape or an
 * outside click closes it, selecting an item both fires its handler and closes the menu. Backs
 * Topbar's organization switcher and table row-action menus; both previously hand-rolled their
 * own open/close/outside-click/backdrop logic independently.
 */
export function Menu({ trigger, items, align = 'start' }: { trigger: ReactNode; items: MenuItemDef[]; align?: 'start' | 'end' }) {
  const [isOpen, setIsOpen] = useState(false)
  const wrapperRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!isOpen) {
      return
    }
    function handlePointerDown(event: MouseEvent) {
      if (wrapperRef.current && !wrapperRef.current.contains(event.target as Node)) {
        setIsOpen(false)
      }
    }
    function handleKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        setIsOpen(false)
      }
    }
    document.addEventListener('mousedown', handlePointerDown)
    document.addEventListener('keydown', handleKeyDown)
    return () => {
      document.removeEventListener('mousedown', handlePointerDown)
      document.removeEventListener('keydown', handleKeyDown)
    }
  }, [isOpen])

  return (
    <div className={styles.wrapper} ref={wrapperRef}>
      <span onClick={() => setIsOpen((open) => !open)}>{trigger}</span>
      {isOpen && (
        <div className={styles.menu} data-align={align} role="menu">
          {items.map((item) => (
            <button
              key={item.key}
              role="menuitem"
              className={styles.item}
              data-tone={item.tone ?? 'default'}
              disabled={item.disabled}
              onClick={() => {
                setIsOpen(false)
                item.onSelect()
              }}
            >
              {item.label}
            </button>
          ))}
        </div>
      )}
    </div>
  )
}

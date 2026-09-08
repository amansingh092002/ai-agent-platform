import styles from './Tabs.module.css'

interface TabsProps {
  tabs: { key: string; label: string }[]
  activeKey: string
  onChange: (key: string) => void
}

export function Tabs({ tabs, activeKey, onChange }: TabsProps) {
  function handleKeyDown(event: React.KeyboardEvent, index: number) {
    if (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft') {
      return
    }
    event.preventDefault()
    const nextIndex = event.key === 'ArrowRight' ? (index + 1) % tabs.length : (index - 1 + tabs.length) % tabs.length
    onChange(tabs[nextIndex].key)
    const nextTabId = `${tabs[nextIndex].key}-tab`
    document.getElementById(nextTabId)?.focus()
  }

  return (
    <div className={styles.tabs} role="tablist">
      {tabs.map((tab, index) => (
        <button
          key={tab.key}
          id={`${tab.key}-tab`}
          role="tab"
          tabIndex={tab.key === activeKey ? 0 : -1}
          aria-selected={tab.key === activeKey}
          className={styles.tab}
          data-active={tab.key === activeKey}
          onClick={() => onChange(tab.key)}
          onKeyDown={(event) => handleKeyDown(event, index)}
        >
          {tab.label}
        </button>
      ))}
    </div>
  )
}

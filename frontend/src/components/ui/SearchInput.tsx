import { forwardRef, type InputHTMLAttributes } from 'react'
import { SearchIcon, CloseIcon } from './icons'
import styles from './SearchInput.module.css'

interface SearchInputProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'type'> {
  onClear?: () => void
}

export const SearchInput = forwardRef<HTMLInputElement, SearchInputProps>(
  ({ className, value, onClear, ...rest }, ref) => (
    <div className={[styles.wrapper, className].filter(Boolean).join(' ')}>
      <SearchIcon className={styles.searchIcon} width={16} height={16} aria-hidden="true" />
      <input ref={ref} type="search" className={styles.input} value={value} {...rest} />
      {onClear && typeof value === 'string' && value.length > 0 && (
        <button type="button" className={styles.clear} onClick={onClear} aria-label="Clear search">
          <CloseIcon width={14} height={14} />
        </button>
      )}
    </div>
  ),
)
SearchInput.displayName = 'SearchInput'

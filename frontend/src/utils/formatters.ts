export function formatNumber(value: number): string {
  return new Intl.NumberFormat('en-US').format(value)
}

/** 1_234_567 -> "1.2M", 420_000 -> "420K". Falls back to a plain formatted number under 1,000. */
export function formatCompactNumber(value: number): string {
  return new Intl.NumberFormat('en-US', { notation: 'compact', maximumFractionDigits: 1 }).format(value)
}

export function formatDate(value: string): string {
  return new Date(value).toLocaleDateString('en-US', { year: 'numeric', month: 'short', day: 'numeric' })
}

export function formatDateTime(value: string): string {
  return new Date(value).toLocaleString('en-US', {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
  })
}

export function formatPercent(numerator: number, denominator: number): number {
  if (denominator <= 0) {
    return 0
  }
  return Math.min(100, Math.round((numerator / denominator) * 100))
}

/** `null` (unknown/not estimated) renders as "--", never a fabricated $0.00. */
export function formatCurrency(value: string | number | null, currency = 'USD'): string {
  if (value === null) {
    return '--'
  }
  return new Intl.NumberFormat('en-US', { style: 'currency', currency }).format(Number(value))
}

/** A 0-1 fraction (e.g. `leadConversionRate`) rendered as a whole percentage; `null` renders as "--". */
export function formatRate(value: number | null): string {
  return value === null ? '--' : `${Math.round(value * 100)}%`
}

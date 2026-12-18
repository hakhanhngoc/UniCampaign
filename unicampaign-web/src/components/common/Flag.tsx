import * as React from 'react'
import { cn } from '@/lib/utils'

/**
 * Quốc kỳ cho ô chọn ngôn ngữ: vi → Việt Nam, lo → Lào, en → Anh. Vẽ SVG vì Windows không hiển thị emoji cờ
 * (🇻🇳 hiện thành hai chữ "VN"). Màu cờ là màu quốc gia cố định nên dùng mã màu trực tiếp, không qua token.
 * Nhận cả mã giao diện (vi/en/lo) lẫn mã ngôn ngữ nội dung (VI/EN/LO).
 */
export function Flag({ lang, className }: { lang: string; className?: string }) {
  const id = React.useId()
  const code = lang.toLowerCase()
  const box = cn('inline-block h-3.5 w-5 shrink-0 overflow-hidden rounded-[2px] shadow-[0_0_0_1px_rgb(0_0_0/0.12)]', className)
  if (code === 'vi')
    return (
      <svg viewBox="0 0 30 20" className={box} aria-hidden="true">
        <rect width="30" height="20" fill="#DA251D" />
        <path fill="#FFFF00" d="M15 4L16.35 8.15H20.71L17.18 10.71L18.53 14.85L15 12.29L11.47 14.85L12.82 10.71L9.29 8.15H13.65Z" />
      </svg>
    )
  if (code === 'lo')
    return (
      <svg viewBox="0 0 30 20" className={box} aria-hidden="true">
        <rect width="30" height="20" fill="#CE1126" />
        <rect y="5" width="30" height="10" fill="#002868" />
        <circle cx="15" cy="10" r="4" fill="#FFFFFF" />
      </svg>
    )
  if (code === 'en')
    return (
      // Cờ Anh 2:1 cắt vừa khung 3:2 (giữ tâm), như các bộ cờ trong ô chọn ngôn ngữ thường làm
      <svg viewBox="0 0 60 30" preserveAspectRatio="xMidYMid slice" className={box} aria-hidden="true">
        <clipPath id={`${id}t`}>
          <path d="M30 15h30v15zv15H0zH0V0zV0h30z" />
        </clipPath>
        <rect width="60" height="30" fill="#012169" />
        <path d="M0 0l60 30M60 0L0 30" stroke="#FFFFFF" strokeWidth="6" />
        <path d="M0 0l60 30M60 0L0 30" stroke="#C8102E" strokeWidth="4" clipPath={`url(#${id}t)`} />
        <path d="M30 0v30M0 15h60" stroke="#FFFFFF" strokeWidth="10" />
        <path d="M30 0v30M0 15h60" stroke="#C8102E" strokeWidth="6" />
      </svg>
    )
  return null
}

/** Nhãn một lựa chọn ngôn ngữ: cờ + tên (dùng trong Select / menu). */
export function LangLabel({ lang, children }: { lang: string; children: React.ReactNode }) {
  return (
    <span className="inline-flex min-w-0 items-center gap-2">
      <Flag lang={lang} />
      <span className="truncate">{children}</span>
    </span>
  )
}

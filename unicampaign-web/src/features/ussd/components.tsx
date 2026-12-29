import { useTranslation } from 'react-i18next'
import { Clock, ListTree } from 'lucide-react'
import type { CampaignAction, UssdWindow } from '@/api/types'
import { ussdProgramId } from './api'
import { Badge } from '@/components/ui/badge'
import { cn } from '@/lib/utils'

/** Khung điện thoại hiển thị tin USSD đầu tiên thuê bao nhận được (giữ xuống dòng như trên máy). */
export function UssdPhoneMock({ content, className }: { content: string | null | undefined; className?: string }) {
  const { t } = useTranslation()
  return (
    <div className={cn('mx-auto w-full max-w-[260px] rounded-3xl border-4 border-foreground/80 bg-muted p-3 shadow-card', className)} data-testid="ussd-phone">
      <div className="mx-auto mb-3 h-1.5 w-12 rounded-full bg-foreground/30" aria-hidden />
      <div className="rounded-xl border bg-card p-3 text-sm shadow-card">
        {content ? (
          <p className="whitespace-pre-wrap break-words font-mono text-[13px] leading-relaxed">{content}</p>
        ) : (
          <p className="text-xs text-muted-foreground italic">{t('ussd.noContent')}</p>
        )}
        <div className="mt-3 flex justify-end gap-3 border-t pt-2 text-xs font-medium text-muted-foreground">
          <span>{t('ussd.phone.cancel')}</span>
          <span className="text-brand-600">{t('ussd.phone.send')}</span>
        </div>
      </div>
    </div>
  )
}

/** Các khung giờ gửi của kịch bản (giờ Lào); khung đang tắt hiện mờ. */
export function UssdWindows({ windows }: { windows: UssdWindow[] }) {
  const { t } = useTranslation()
  if (windows.length === 0) return <p className="text-sm text-muted-foreground">{t('ussd.noWindows')}</p>
  return (
    <ul className="flex flex-wrap gap-2" data-testid="ussd-windows">
      {windows.map((w, i) => (
        <li key={i}>
          <Badge variant={w.status === 1 ? 'info' : 'neutral'} className={cn('tabular', w.status !== 1 && 'line-through')} title={t(w.status === 1 ? 'ussd.status.1' : 'ussd.status.0')}>
            <Clock className="size-3" />
            {w.from}–{w.to}
          </Badge>
        </li>
      ))}
    </ul>
  )
}

/** Tóm tắt kịch bản của hành động USSD ("Kịch bản USSD #id") ở trang chi tiết / popup duyệt; null nếu chưa chọn kịch bản. */
export function UssdActionScript({ a, className }: { a: CampaignAction; className?: string }) {
  const { t } = useTranslation()
  const id = a.type === 'NOTIFICATION_USSD' ? ussdProgramId(a.templateId) : null
  if (id == null) return null
  return (
    <p className={cn('flex items-center gap-1.5 text-[13px] text-muted-foreground', className)} data-testid="ussd-action-script">
      <ListTree className="size-3.5 shrink-0 text-brand-600" />
      {t('ussd.actionScript', { id })}
    </p>
  )
}

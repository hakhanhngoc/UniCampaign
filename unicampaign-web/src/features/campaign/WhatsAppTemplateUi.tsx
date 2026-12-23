import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { FileText, Image as ImageIcon, MessageCircle, Video } from 'lucide-react'
import type { WhatsAppMessage, WhatsAppTemplate } from '@/api/types'
import { Field } from '@/components/common/dialogs'
import { Input } from '@/components/ui/input'
import { cn } from '@/lib/utils'
import { waNeedsHeader } from './whatsapp'

const HEADER_ICON: Record<string, typeof ImageIcon> = { IMAGE: ImageIcon, VIDEO: Video, DOCUMENT: FileText }

/** Thân template với {{n}} đã thay bằng giá trị nhập (ô trống giữ nguyên {{n}}). */
function renderBody(body: string, params: string[]) {
  const parts: React.ReactNode[] = []
  let last = 0
  for (const m of body.matchAll(/\{\{\s*(\d{1,3})\s*\}\}/g)) {
    const i = Number(m[1]) - 1
    parts.push(body.slice(last, m.index))
    const v = params[i]?.trim()
    parts.push(
      <mark key={m.index} className={cn('rounded px-0.5', v ? 'bg-success-soft text-foreground' : 'bg-warning-soft text-warning')}>
        {v || m[0]}
      </mark>,
    )
    last = (m.index ?? 0) + m[0].length
  }
  parts.push(body.slice(last))
  return parts
}

/** Xem trước tin template như trên WhatsApp: header, thân đã thay tham số, chân, các nút. */
export function WhatsAppPreview({ tpl, message }: { tpl: WhatsAppTemplate; message: WhatsAppMessage | null | undefined }) {
  const { t } = useTranslation()
  const headerType = tpl.headerType?.toUpperCase() ?? null
  const icon = headerType ? HEADER_ICON[headerType] : undefined
  return (
    <div className="grid gap-2 rounded-xl border bg-muted/40 p-3">
      <span className="flex items-center gap-1.5 text-xs font-medium text-muted-foreground">
        <MessageCircle className="size-3.5" />
        {t('whatsapp.preview')}
      </span>
      <div className="grid max-w-sm gap-1.5 rounded-lg bg-card p-3 text-sm shadow-sm">
        {icon && (
          <span className="flex items-center gap-1.5 rounded-md bg-muted px-2 py-3 text-xs text-muted-foreground">
            {React.createElement(icon, { className: 'size-4' })}
            <span className="truncate">{message?.header?.trim() || t(`whatsapp.header.${headerType}`)}</span>
          </span>
        )}
        {headerType === 'TEXT' && tpl.header && <span className="font-semibold">{tpl.header}</span>}
        <p className="whitespace-pre-wrap break-words">{renderBody(tpl.body ?? '', message?.params ?? [])}</p>
        {tpl.footer && <p className="text-xs text-muted-foreground">{tpl.footer}</p>}
        {tpl.buttons.length > 0 && (
          <div className="grid gap-1 border-t pt-1.5">
            {tpl.buttons.map((b, i) => (
              <span key={i} className="text-center text-xs font-medium text-info">
                {b}
              </span>
            ))}
          </div>
        )}
      </div>
    </div>
  )
}

/** Ô nhập tham số của template: link header media, giá trị {{n}} của thân, phần động của nút. */
export function WhatsAppParamFields({
  tpl,
  message,
  onChange,
  disabled,
}: {
  tpl: WhatsAppTemplate
  message: WhatsAppMessage
  onChange: (m: WhatsAppMessage) => void
  disabled?: boolean
}) {
  const { t } = useTranslation()
  const setAt = (key: 'params' | 'buttonParams', i: number, v: string) => {
    const next = [...(message[key] ?? [])]
    next[i] = v
    onChange({ ...message, [key]: next })
  }
  const header = message.header ?? ''
  const headerBad = !!header.trim() && !/^https?:\/\/\S+$/i.test(header.trim())
  return (
    <div className="grid gap-3">
      {waNeedsHeader(tpl.headerType) && (
        <Field
          label={t('whatsapp.headerUrl', { type: t(`whatsapp.header.${tpl.headerType?.toUpperCase()}`) })}
          required
          hint={t('whatsapp.headerUrlHint')}
          error={headerBad ? t('whatsapp.headerUrlInvalid') : null}
        >
          <Input type="url" value={header} onChange={(e) => onChange({ ...message, header: e.target.value })} placeholder="https://" className="font-mono" maxLength={1024} disabled={disabled} />
        </Field>
      )}
      {tpl.bodyParams > 0 && (
        <div className="grid gap-3 sm:grid-cols-2">
          {Array.from({ length: tpl.bodyParams }, (_, i) => (
            <Field key={i} label={t('whatsapp.param', { n: i + 1 })} required>
              <Input value={message.params?.[i] ?? ''} onChange={(e) => setAt('params', i, e.target.value)} placeholder={tpl.bodyExamples[i] || `{{${i + 1}}}`} maxLength={1024} disabled={disabled} />
            </Field>
          ))}
        </div>
      )}
      {tpl.buttonParams > 0 && (
        <div className="grid gap-3 sm:grid-cols-2">
          {Array.from({ length: tpl.buttonParams }, (_, i) => (
            <Field key={i} label={t('whatsapp.buttonParam', { n: i + 1 })} required hint={t('whatsapp.buttonParamHint')}>
              <Input value={message.buttonParams?.[i] ?? ''} onChange={(e) => setAt('buttonParams', i, e.target.value)} className="font-mono" maxLength={1024} disabled={disabled} />
            </Field>
          ))}
        </div>
      )}
    </div>
  )
}

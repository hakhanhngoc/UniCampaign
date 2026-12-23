import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { toast } from 'sonner'
import { CheckCircle2, Copy, ListChecks, RefreshCw, Send, Webhook, XCircle } from 'lucide-react'
import { API_BASE, ApiError } from '@/api/client'
import type { SenderNumber, WhatsAppMessage, WhatsAppTemplate, WhatsAppTestSendResult } from '@/api/types'
import { useSenderWhatsappTemplates, useWhatsappTestSend } from '@/features/campaign/api'
import { waMessageError, waMessageFor, waTemplateKey } from '@/features/campaign/whatsapp'
import { WhatsAppParamFields, WhatsAppPreview } from '@/features/campaign/WhatsAppTemplateUi'
import { Field } from '@/components/common/dialogs'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { fmtDateTime } from '@/lib/format'
import { errorReason, notifyFail, notifyOk } from '@/lib/notify'
import { cn } from '@/lib/utils'

/** URL công khai của webhook: gốc trang + API_BASE (/api/v1) + /webhooks/ada/{token}. */
function webhookUrl(token: string) {
  const base = API_BASE.startsWith('http') ? API_BASE : `${window.location.origin}${API_BASE}`
  return `${base.replace(/\/+$/, '')}/webhooks/ada/${token}`
}

/** Chép chữ: clipboard API chỉ có ở HTTPS / localhost — server nội bộ chạy http nên cần cách cũ. */
async function copyText(text: string, box: HTMLElement | null) {
  if (window.isSecureContext && navigator.clipboard) return navigator.clipboard.writeText(text)
  const ta = document.createElement('textarea')
  ta.value = text
  ta.setAttribute('readonly', '')
  ta.className = 'fixed top-0 left-0 opacity-0'
  ;(box ?? document.body).appendChild(ta)
  ta.select()
  const ok = document.execCommand('copy')
  ta.remove()
  if (!ok) throw new Error('copy')
}

/** URL webhook trạng thái giao tin cần đặt ở ADA BMP (Channel → Link WhatsApp → Webhook URL). */
export function WhatsAppWebhookSection({ token }: { token: string | null | undefined }) {
  const { t } = useTranslation()
  const box = React.useRef<HTMLDivElement>(null)
  const url = token ? webhookUrl(token) : null
  const copy = async () => {
    if (!url) return
    try {
      await copyText(url, box.current)
      toast.success(t('whatsapp.webhook.copied'))
    } catch {
      toast.error(t('whatsapp.webhook.copyFailed'))
    }
  }
  return (
    <section ref={box} className="grid gap-3 rounded-xl border p-4">
      <div>
        <h4 className="flex items-center gap-1.5 text-sm font-semibold">
          <Webhook className="size-4 text-muted-foreground" />
          {t('whatsapp.webhook.title')}
        </h4>
        <p className="mt-1 text-xs text-muted-foreground">{t('whatsapp.webhook.desc')}</p>
      </div>
      {url ? (
        <div className="flex gap-2">
          <Input value={url} readOnly className="font-mono text-xs" aria-label={t('whatsapp.webhook.title')} onFocus={(e) => e.currentTarget.select()} />
          <Button type="button" variant="outline" size="sm" onClick={copy}>
            <Copy />
            {t('whatsapp.webhook.copy')}
          </Button>
        </div>
      ) : (
        <p className="text-sm text-muted-foreground">{t('whatsapp.webhook.afterSave')}</p>
      )}
      <p className="text-xs text-muted-foreground">{t('whatsapp.webhook.reachNote')}</p>
    </section>
  )
}

const STATUS_TONE: Record<string, 'success' | 'danger' | 'warning'> = { APPROVED: 'success', REJECTED: 'danger', PENDING: 'warning' }

/**
 * Template của brand trên ADA (đọc khi bấm "Tải template" — mỗi lần là một lần gọi ADA) và gửi thử một tin template thật
 * tới một số. Chỉ dùng được khi brand đã lưu cấu hình kết nối.
 */
export function WhatsAppTemplatesSection({ live, canUse, hint }: { live: SenderNumber | null; canUse: boolean; hint: string | null }) {
  const { t } = useTranslation()
  const [load, setLoad] = React.useState(false)
  const q = useSenderWhatsappTemplates(live?.id ?? null, load && canUse)
  const templates = q.data?.ok ? q.data.templates : []
  const [key, setKey] = React.useState('')
  const tpl = templates.find((x) => waTemplateKey(x.name, x.language) === key) ?? null
  const loadError = q.isError ? errorReason(q.error) : q.data && !q.data.ok ? `${t(`sending.test.${q.data.code}`)}${q.data.detail ? ` — ${q.data.detail}` : ''}` : null

  return (
    <section className="grid gap-4 rounded-xl border p-4">
      <div className="flex flex-wrap items-center gap-3">
        <div className="min-w-0 flex-1">
          <h4 className="flex items-center gap-1.5 text-sm font-semibold">
            <ListChecks className="size-4 text-muted-foreground" />
            {t('whatsapp.templates.title')}
          </h4>
          <p className="mt-1 text-xs text-muted-foreground">{t('whatsapp.templates.desc')}</p>
        </div>
        <Button type="button" variant="outline" size="sm" disabled={!canUse} loading={q.isFetching} onClick={() => (load ? q.refetch() : setLoad(true))}>
          <RefreshCw />
          {load ? t('whatsapp.templates.reload') : t('whatsapp.templates.load')}
        </Button>
      </div>
      {!canUse && hint && <p className="text-xs text-muted-foreground">{hint}</p>}
      {loadError && <p className="text-sm text-danger">{t('whatsapp.loadFailed', { reason: loadError })}</p>}
      {q.data?.ok && !templates.length && <p className="text-sm text-muted-foreground">{t('whatsapp.templates.empty')}</p>}
      {templates.length > 0 && (
        <div className="max-h-64 overflow-auto rounded-lg border">
          <table className="w-full text-sm">
            <thead className="sticky top-0 bg-muted/60 text-left text-xs text-muted-foreground">
              <tr>
                <th className="px-3 py-2 font-medium">{t('whatsapp.templates.name')}</th>
                <th className="px-3 py-2 font-medium">{t('whatsapp.templates.language')}</th>
                <th className="px-3 py-2 font-medium">{t('whatsapp.templates.category')}</th>
                <th className="px-3 py-2 font-medium">{t('whatsapp.templates.header')}</th>
                <th className="px-3 py-2 text-right font-medium">{t('whatsapp.templates.params')}</th>
                <th className="px-3 py-2 font-medium">{t('whatsapp.templates.status')}</th>
              </tr>
            </thead>
            <tbody>
              {templates.map((x) => (
                <tr key={waTemplateKey(x.name, x.language)} className="border-t">
                  <td className="px-3 py-2 font-mono text-xs">{x.name}</td>
                  <td className="px-3 py-2">{x.language ?? '—'}</td>
                  <td className="px-3 py-2 text-xs">{x.category ? t(`whatsapp.category.${x.category}`, { defaultValue: x.category }) : '—'}</td>
                  <td className="px-3 py-2 text-xs">{x.headerType ? t(`whatsapp.header.${x.headerType}`, { defaultValue: x.headerType }) : '—'}</td>
                  <td className="px-3 py-2 text-right tabular">{x.bodyParams + x.buttonParams}</td>
                  <td className="px-3 py-2">
                    <Badge variant={STATUS_TONE[x.status ?? ''] ?? 'neutral'}>
                      {x.status ? t(`whatsapp.status.${x.status}`, { defaultValue: x.status }) : '—'}
                    </Badge>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {templates.length > 0 && live && (
        <TestSend
          senderId={live.id}
          templates={templates.filter((x) => x.status === 'APPROVED')}
          selectedKey={key}
          onSelect={setKey}
          tpl={tpl?.status === 'APPROVED' ? tpl : null}
        />
      )}
    </section>
  )
}

function TestSend({
  senderId,
  templates,
  selectedKey,
  onSelect,
  tpl,
}: {
  senderId: number
  templates: WhatsAppTemplate[]
  selectedKey: string
  onSelect: (k: string) => void
  tpl: WhatsAppTemplate | null
}) {
  const { t } = useTranslation()
  const send = useWhatsappTestSend()
  const [isdn, setIsdn] = React.useState('')
  const [message, setMessage] = React.useState<WhatsAppMessage | null>(null)
  const [errors, setErrors] = React.useState<Record<string, string>>({})
  const [result, setResult] = React.useState<WhatsAppTestSendResult | null>(null)
  const msgError = tpl ? waMessageError(tpl.name, message) : 'campaign.wizard.err.waTemplate'
  const ready = !!tpl && !!message && isdn.trim() !== '' && !msgError

  const submit = () => {
    if (!tpl || !message || !ready) return
    setErrors({})
    send.mutate(
      {
        id: senderId,
        isdn: isdn.trim(),
        templateName: tpl.name,
        templateLang: message.templateLang ?? '',
        params: message.params,
        headerType: message.headerType,
        header: message.header,
        buttonParams: message.buttonParams,
      },
      {
        onSuccess: (r) => {
          setResult(r)
          if (r.ok) notifyOk(t('notify.action.testSend'), t('sending.testSend.sent', { receiver: r.receiver }))
          else notifyFail(t('notify.action.testSend'), `${t(`sending.test.${r.code}`)}${r.detail ? ` — ${r.detail}` : ''}`)
        },
        onError: (e) => {
          if (e instanceof ApiError && e.errors.length) setErrors(Object.fromEntries(e.errors.map((x) => [x.field, x.message])))
          notifyFail(t('notify.action.testSend'), e)
        },
      },
    )
  }

  return (
    <div className="grid gap-4 border-t pt-4">
      <div>
        <h5 className="text-sm font-semibold">{t('whatsapp.testSend.title')}</h5>
        <p className="mt-1 text-xs text-muted-foreground">{t('whatsapp.testSend.desc')}</p>
      </div>
      <div className="grid items-start gap-4 sm:grid-cols-2">
        <Field label={t('campaign.wizard.waTemplate')} required error={errors.templateName ?? errors.templateLang ?? null}>
          <Select
            value={selectedKey}
            onValueChange={(k) => {
              onSelect(k)
              const next = templates.find((x) => waTemplateKey(x.name, x.language) === k)
              setMessage(next ? waMessageFor(next, null) : null)
              setResult(null)
            }}
            options={templates.map((x) => ({ value: waTemplateKey(x.name, x.language), label: `${x.name} · ${x.language ?? '—'}` }))}
            placeholder={t('whatsapp.templatePh')}
            aria-label={t('campaign.wizard.waTemplate')}
          />
        </Field>
        <Field label={t('sending.testSend.isdn')} required error={errors.isdn ?? null} hint={t('sending.testSend.isdnHint')}>
          <Input value={isdn} onChange={(e) => setIsdn(e.target.value)} inputMode="tel" className="font-mono" maxLength={32} autoComplete="off" />
        </Field>
      </div>
      {tpl && message && (
        <div className="grid items-start gap-4 lg:grid-cols-[1fr_18rem]">
          <WhatsAppParamFields tpl={tpl} message={message} onChange={setMessage} />
          <WhatsAppPreview tpl={tpl} message={message} />
        </div>
      )}
      <div className="flex flex-wrap items-center gap-3">
        <Button type="button" variant="outline" size="sm" onClick={submit} disabled={!ready} loading={send.isPending}>
          <Send />
          {t('whatsapp.testSend.send')}
        </Button>
        {tpl && msgError && <span className="text-xs text-muted-foreground">{t(msgError)}</span>}
      </div>
      {result && (
        <p className={cn('flex items-start gap-1.5 text-sm', result.ok ? 'text-success' : 'text-danger')}>
          {result.ok ? <CheckCircle2 className="mt-0.5 size-4 shrink-0" /> : <XCircle className="mt-0.5 size-4 shrink-0" />}
          <span>
            {t(`sending.test.${result.code}`)}
            {result.detail && <span className="text-muted-foreground"> — {result.detail}</span>}
            <span className="block text-xs text-muted-foreground tabular">
              {fmtDateTime(result.sentAt)} · <span className="font-mono">{result.receiver}</span>
              {result.latencyMs != null && ` · ${t('sending.conn.latency', { ms: result.latencyMs })}`}
            </span>
          </span>
        </p>
      )}
    </div>
  )
}

import { useTranslation } from 'react-i18next'
import type { CampaignAction } from '@/api/types'
import { useAvailableWhatsappTemplates } from '@/features/campaign/api'
import { waMessageFor, waTemplateKey } from '@/features/campaign/whatsapp'
import { WhatsAppParamFields, WhatsAppPreview } from '@/features/campaign/WhatsAppTemplateUi'
import { Field } from '@/components/common/dialogs'
import { Skeleton } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { errorReason } from '@/lib/notify'

/**
 * Hành động WhatsApp: chọn template đã được Meta duyệt của brand (đọc thật từ ADA), nhập tham số {{n}} / link header /
 * phần động của nút, xem trước tin. Tên template lưu ở `templateId`, phần còn lại ở `whatsapp`.
 */
export function WhatsAppAction({ a, onChange }: { a: CampaignAction; onChange: (a: CampaignAction) => void }) {
  const { t } = useTranslation()
  const sender = a.senderId?.trim() || null
  const q = useAvailableWhatsappTemplates(sender)
  const templates = q.data?.ok ? q.data.templates : []
  const storedKey = a.templateId ? waTemplateKey(a.templateId, a.whatsapp?.templateLang) : ''
  const tpl = templates.find((x) => waTemplateKey(x.name, x.language) === storedKey) ?? null
  // Template đã lưu nhưng không còn trong danh sách đã duyệt (bị xoá / đổi trạng thái / brand khác) — vẫn hiện để đổi
  const missing = !!a.templateId && !!q.data?.ok && !tpl
  const options = templates.map((x) => ({
    value: waTemplateKey(x.name, x.language),
    label: `${x.name} · ${x.language ?? '—'}${x.category ? ` · ${t(`whatsapp.category.${x.category}`, { defaultValue: x.category })}` : ''}`,
  }))
  if (missing) options.unshift({ value: storedKey, label: `${a.templateId} · ${a.whatsapp?.templateLang ?? '—'} (${t('whatsapp.templateMissing')})` })

  const loadError = q.isError ? errorReason(q.error) : q.data && !q.data.ok ? `${t(`sending.test.${q.data.code}`)}${q.data.detail ? ` — ${q.data.detail}` : ''}` : null

  return (
    <div className="grid gap-4">
      <Field
        label={t('campaign.wizard.waTemplate')}
        required
        hint={!sender ? t('whatsapp.chooseBrandFirst') : q.data?.ok && !templates.length ? t('whatsapp.noApproved') : t('campaign.wizard.waHint')}
        error={missing ? t('whatsapp.templateMissingHint') : loadError ? t('whatsapp.loadFailed', { reason: loadError }) : null}
      >
        {sender && q.isLoading ? (
          <Skeleton className="h-9 w-full" />
        ) : (
          <Select
            value={storedKey}
            onValueChange={(v) => {
              const next = templates.find((x) => waTemplateKey(x.name, x.language) === v)
              if (next) onChange({ ...a, templateId: next.name, whatsapp: waMessageFor(next, a.whatsapp) })
            }}
            options={options}
            placeholder={t('whatsapp.templatePh')}
            disabled={!sender || !templates.length}
            aria-label={t('campaign.wizard.waTemplate')}
          />
        )}
      </Field>
      {tpl && a.whatsapp && (
        <div className="grid items-start gap-4 lg:grid-cols-[1fr_20rem]">
          <WhatsAppParamFields tpl={tpl} message={a.whatsapp} onChange={(w) => onChange({ ...a, whatsapp: w })} />
          <WhatsAppPreview tpl={tpl} message={a.whatsapp} />
        </div>
      )}
      {tpl && !tpl.bodyParams && !tpl.buttonParams && !tpl.headerType && (
        <p className="text-xs text-muted-foreground">{t('whatsapp.noParams')}</p>
      )}
    </div>
  )
}

import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Info } from 'lucide-react'
import type { CampaignAction } from '@/api/types'
import { useAvailableUssdScript, useAvailableUssdScripts, ussdProgramId } from '@/features/ussd/api'
import { UssdPhoneMock, UssdWindows } from '@/features/ussd/components'
import { Field } from '@/components/common/dialogs'
import { SearchInput } from '@/components/common/SearchInput'
import { Skeleton } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { errorReason } from '@/lib/notify'

/**
 * Hành động USSD Push: chọn một kịch bản đang bật của hệ thống USSD (đọc thật qua BE), lưu programId dạng chuỗi ở
 * `templateId`; nội dung, menu và khung giờ gửi do kịch bản quyết định. Hành động USSD cũ (có nội dung, chưa có kịch bản)
 * vẫn hiện nội dung cũ để người dùng biết cần chọn kịch bản.
 */
export function UssdScriptPicker({ a, onChange }: { a: CampaignAction; onChange: (a: CampaignAction) => void }) {
  const { t } = useTranslation()
  const [keyword, setKeyword] = React.useState('')
  const list = useAvailableUssdScripts(keyword)
  const programId = ussdProgramId(a.templateId)
  const preview = useAvailableUssdScript(programId)
  const scripts = list.data?.items ?? []
  const options = scripts.map((s) => ({ value: String(s.programId), label: `#${s.programId} — ${s.name} · ${t(`ussd.pushType.${s.pushType}`)}` }))
  // Kịch bản đã chọn không nằm trong kết quả tìm hiện tại — vẫn giữ trong danh sách để Select hiện đúng nhãn
  if (programId != null && !options.some((o) => o.value === String(programId))) {
    options.unshift({ value: String(programId), label: preview.data ? `#${programId} — ${preview.data.name}` : `#${programId}` })
  }
  const loadError = list.isError ? errorReason(list.error) : null
  const legacy = programId == null && !!a.content?.trim()

  return (
    <div className="grid gap-4">
      <Field
        label={t('ussd.wizard.script')}
        required
        hint={list.data && !scripts.length && !keyword ? t('ussd.wizard.noScripts') : t('ussd.wizard.scriptHint')}
        error={loadError ? t('ussd.wizard.loadFailed', { reason: loadError }) : preview.isError ? errorReason(preview.error) : null}
      >
        <div className="grid gap-2 sm:grid-cols-[minmax(0,14rem)_1fr]">
          <SearchInput value={keyword} onChange={setKeyword} placeholder={t('ussd.wizard.searchPh')} className="sm:w-full" />
          {list.isLoading ? (
            <Skeleton className="h-9 w-full" />
          ) : (
            <Select
              value={programId != null ? String(programId) : ''}
              onValueChange={(v) => onChange({ ...a, templateId: v || null })}
              options={options}
              placeholder={t('ussd.wizard.scriptPh')}
              disabled={!options.length}
              aria-label={t('ussd.wizard.script')}
            />
          )}
        </div>
      </Field>

      {legacy && (
        <div className="rounded-lg border border-warning/25 bg-warning-soft/70 px-3 py-2 text-xs">
          <p className="font-medium text-warning">{t('ussd.wizard.legacy')}</p>
          <p className="mt-1 whitespace-pre-wrap break-words font-mono text-muted-foreground">{a.content}</p>
        </div>
      )}

      {programId != null &&
        (preview.isLoading ? (
          <Skeleton className="h-48" />
        ) : preview.data ? (
          <div className="grid items-start gap-4 rounded-xl border bg-muted/30 p-4 lg:grid-cols-[1fr_16rem]" data-testid="ussd-preview">
            <div className="grid content-start gap-3 text-sm">
              <div>
                <div className="font-medium">{preview.data.name}</div>
                <div className="text-xs text-muted-foreground">
                  #{preview.data.programId} · {t(`ussd.pushType.${preview.data.pushType}`)}
                </div>
              </div>
              <div>
                <h5 className="mb-1.5 text-xs font-medium text-muted-foreground">{t('ussd.script.windows')}</h5>
                <UssdWindows windows={preview.data.windows} />
              </div>
              <p className="flex gap-1.5 text-xs text-muted-foreground">
                <Info className="mt-px size-3.5 shrink-0" />
                {t('ussd.wizard.windowNote')}
              </p>
            </div>
            <UssdPhoneMock content={preview.data.content} />
          </div>
        ) : null)}
    </div>
  )
}

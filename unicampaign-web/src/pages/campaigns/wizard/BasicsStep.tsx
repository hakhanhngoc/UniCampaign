import { useTranslation } from 'react-i18next'
import { FlaskConical, GitBranch, ListChecks, Rocket, Zap } from 'lucide-react'
import type { CampaignInput, EventTemplate } from '@/api/types'
import { Field } from '@/components/common/dialogs'
import { LangLabel } from '@/components/common/Flag'
import { Input, Textarea } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { SegmentedRadio } from '@/components/ui/misc'
import { cn } from '@/lib/utils'
import { GroupField } from './GroupField'
import { EVENT_TEMPLATES } from './actionMeta'

/**
 * Bước 1 · Thông tin cơ bản. Hình thức (Chính thức / Thử nghiệm) và loại (Danh sách cố định / Theo sự kiện) là hai nhóm nút
 * một dòng, mô tả của lựa chọn đang chọn hiện ngay dưới: bỏ 4 thẻ lớn cũ chiếm ~2 hàng. Khung rộng thì hai nhóm đứng cạnh
 * nhau, khung hẹp (≤ 48rem, vd. 1024px) thì xếp dọc. Nhóm, ngôn ngữ (và template sự kiện) chung một hàng.
 * Chiến dịch kế thừa: băng giải thích ở trên, loại "Theo sự kiện" bị khoá (chuỗi chỉ chạy danh sách cố định).
 */
export function BasicsStep({
  draft,
  set,
  nameError,
  onNameChange,
  inherited,
  groupLocked,
}: {
  draft: CampaignInput
  set: <K extends keyof CampaignInput>(k: K, v: CampaignInput[K]) => void
  /** Lỗi 409 CAMPAIGN_NAME_DUPLICATE hiển thị ngay ở trường Tên (QA DEV-004) */
  nameError: string | null
  onNameChange: (name: string) => void
  /** Chiến dịch kế thừa (có nguồn, hoặc tạo bằng "Tạo chiến dịch kế thừa") */
  inherited?: boolean
  /** Câu giải thích khi không đổi được nhóm; null = đổi được */
  groupLocked?: string | null
}) {
  const { t } = useTranslation()
  const event = draft.type === 'EVENT'
  return (
    <div className="@container grid gap-5">
      {inherited && (
        <div className="flex items-start gap-3 rounded-xl border border-info/25 bg-info-soft px-4 py-3 text-sm">
          <GitBranch className="mt-0.5 size-4 shrink-0 text-info" />
          <p>{t('chain.wizard.banner')}</p>
        </div>
      )}
      <div className="grid gap-5 @3xl:grid-cols-2">
        <Field label={t('campaign.wizard.modeLabel')} hint={t(`campaign.mode.${draft.mode}_desc`)}>
          <SegmentedRadio
            aria-label={t('campaign.wizard.modeLabel')}
            value={draft.mode}
            onValueChange={(v) => set('mode', v as CampaignInput['mode'])}
            options={[
              { value: 'OFFICIAL', icon: <Rocket />, label: t('campaign.mode.OFFICIAL') },
              { value: 'TEST', icon: <FlaskConical />, label: t('campaign.mode.TEST') },
            ]}
          />
        </Field>
        <Field label={t('campaign.wizard.typeLabel')} hint={inherited ? t('chain.wizard.eventOff') : t(`campaign.type.${draft.type}_desc`)}>
          <SegmentedRadio
            aria-label={t('campaign.wizard.typeLabel')}
            value={draft.type}
            onValueChange={(v) => set('type', v as CampaignInput['type'])}
            options={[
              { value: 'STATIC', icon: <ListChecks />, label: t('campaign.type.STATIC') },
              { value: 'EVENT', icon: <Zap />, label: t('campaign.type.EVENT'), disabled: inherited, title: inherited ? t('chain.wizard.eventOff') : undefined },
            ]}
          />
        </Field>
      </div>

      <Field label={t('campaign.wizard.name')} required error={nameError}>
        <Input value={draft.name} onChange={(e) => onNameChange(e.target.value)} placeholder={t('campaign.wizard.namePh')} maxLength={150} aria-invalid={!!nameError} />
      </Field>

      <div className={cn('grid gap-4 @xl:grid-cols-2', event && '@4xl:grid-cols-3')}>
        {event && (
          <Field label={t('campaign.wizard.eventTemplate')} required className="@xl:col-span-2 @4xl:col-span-1">
            <Select value={draft.eventTemplate ?? ''} onValueChange={(v) => set('eventTemplate', v as EventTemplate)} options={EVENT_TEMPLATES.map((e) => ({ value: e, label: t(`campaign.event.${e}`) }))} placeholder={t('common.choose')} />
          </Field>
        )}
        <Field label={t('campaign.wizard.group')}>
          <GroupField value={draft.groupId} onChange={(id) => set('groupId', id)} locked={groupLocked} />
        </Field>
        <Field label={t('campaign.wizard.language')}>
          <Select
            value={draft.language}
            onValueChange={(v) => set('language', v as CampaignInput['language'])}
            options={(['LO', 'EN', 'VI'] as const).map((l) => ({ value: l, label: <LangLabel lang={l}>{t(`langName.${l}`)}</LangLabel> }))}
          />
        </Field>
      </div>

      <Field label={t('campaign.wizard.description')}>
        <Textarea value={draft.description ?? ''} onChange={(e) => set('description', e.target.value)} rows={2} />
      </Field>
    </div>
  )
}

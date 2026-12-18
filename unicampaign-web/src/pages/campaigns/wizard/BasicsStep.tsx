import { useTranslation } from 'react-i18next'
import { FlaskConical, ListChecks, Rocket, Zap } from 'lucide-react'
import type { CampaignInput, EventTemplate } from '@/api/types'
import { useCampaignGroups } from '@/features/campaign/api'
import { Field } from '@/components/common/dialogs'
import { LangLabel } from '@/components/common/Flag'
import { Input, Textarea } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { SegmentedRadio } from '@/components/ui/misc'
import { cn } from '@/lib/utils'
import { NewGroupButton } from './NewGroupButton'
import { EVENT_TEMPLATES } from './actionMeta'

/**
 * Bước 1 · Thông tin cơ bản. Hình thức (Chính thức / Thử nghiệm) và loại (Danh sách cố định / Theo sự kiện) là hai nhóm nút
 * một dòng, mô tả của lựa chọn đang chọn hiện ngay dưới: bỏ 4 thẻ lớn cũ chiếm ~2 hàng. Khung rộng thì hai nhóm đứng cạnh
 * nhau, khung hẹp (≤ 48rem, vd. 1024px) thì xếp dọc. Nhóm, ngôn ngữ (và template sự kiện) chung một hàng.
 */
export function BasicsStep({
  draft,
  set,
  nameError,
  onNameChange,
}: {
  draft: CampaignInput
  set: <K extends keyof CampaignInput>(k: K, v: CampaignInput[K]) => void
  /** Lỗi 409 CAMPAIGN_NAME_DUPLICATE hiển thị ngay ở trường Tên (QA DEV-004) */
  nameError: string | null
  onNameChange: (name: string) => void
}) {
  const { t } = useTranslation()
  const groups = useCampaignGroups()
  const event = draft.type === 'EVENT'
  return (
    <div className="@container grid gap-5">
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
        <Field label={t('campaign.wizard.typeLabel')} hint={t(`campaign.type.${draft.type}_desc`)}>
          <SegmentedRadio
            aria-label={t('campaign.wizard.typeLabel')}
            value={draft.type}
            onValueChange={(v) => set('type', v as CampaignInput['type'])}
            options={[
              { value: 'STATIC', icon: <ListChecks />, label: t('campaign.type.STATIC') },
              { value: 'EVENT', icon: <Zap />, label: t('campaign.type.EVENT') },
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
          <div className="flex gap-2">
            <div className="min-w-0 flex-1">
              <Select value={draft.groupId ? String(draft.groupId) : ''} onValueChange={(v) => set('groupId', v ? Number(v) : null)} allLabel={t('campaign.wizard.noGroup')} options={(groups.data ?? []).map((g) => ({ value: String(g.id), label: g.name }))} />
            </div>
            <NewGroupButton onCreated={(id) => set('groupId', id)} />
          </div>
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

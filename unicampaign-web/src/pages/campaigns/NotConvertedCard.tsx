import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { FileSpreadsheet, UserX, Users } from 'lucide-react'
import type { CampaignDetail } from '@/api/types'
import { exportNotConverted, useCreateNotConvertedSegment, useNotConvertedSummary } from '@/features/campaign/api'
import { useCan } from '@/features/auth/permissions'
import { Field, FormDialog } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input, Textarea } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/misc'
import { ApiError } from '@/api/client'
import { fmtDate, fmtNumber } from '@/lib/format'
import { notifyFail, notifyOk } from '@/lib/notify'

/**
 * "Khách chưa đạt mục tiêu": khách đã nhận tin (SENT) của chiến dịch nhưng chưa thoả điều kiện mục tiêu tự động trên dữ liệu
 * thuê bao mới nhất. Tạo tệp khách hàng "Từ kết quả chiến dịch" (danh sách chốt lúc tạo) hoặc xuất Excel (số đầy đủ, BE ghi
 * nhật ký). Chỉ đo được với mục tiêu tự động có điều kiện; còn lại hiện lý do.
 */
export function NotConvertedCard({ c }: { c: CampaignDetail }) {
  const { t } = useTranslation()
  const can = useCan()
  const q = useNotConvertedSummary(c.id, true)
  const [formOpen, setFormOpen] = React.useState(false)
  const [seq, setSeq] = React.useState(0)
  const [exporting, setExporting] = React.useState(false)
  const s = q.data

  if (q.isLoading) return <Skeleton className="h-24 w-full rounded-xl" />
  if (!s) return null

  const manage = can('SEGMENT_MANAGE')
  const empty = s.notConverted === 0
  const doExport = async () => {
    const action = t('notify.action.export')
    setExporting(true)
    try {
      await exportNotConverted(c.id, c.code)
      notifyOk(action, t('campaign.notConverted.exportDetail', { n: fmtNumber(s.notConverted) }))
    } catch (e) {
      notifyFail(action, e)
    } finally {
      setExporting(false)
    }
  }

  return (
    <Card data-testid="not-converted">
      <CardContent className="flex flex-wrap items-center gap-4 pt-6">
        <div className="flex min-w-0 flex-1 items-start gap-3">
          <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-warning-soft text-warning">
            <UserX className="size-4" />
          </span>
          <div className="min-w-0">
            <h3 className="font-semibold">{t('campaign.notConverted.title')}</h3>
            {!s.measurable ? (
              <p className="text-sm text-muted-foreground">{t(`campaign.notConverted.reason.${s.reason ?? 'GOAL_NOT_AUTO'}`)}</p>
            ) : (
              <p className="text-sm text-muted-foreground">
                <span className="font-semibold text-foreground tabular">{fmtNumber(s.notConverted)}</span>
                {' '}
                {t('campaign.notConverted.ofSent', { sent: fmtNumber(s.sent) })}
                {' · '}
                {s.snapshotDay ? t('campaign.notConverted.snapshot', { day: fmtDate(s.snapshotDay) }) : t('campaign.notConverted.noSnapshot')}
              </p>
            )}
          </div>
        </div>
        {s.measurable && manage && (
          <div className="flex flex-wrap gap-2">
            <Button
              type="button"
              variant="outline"
              size="sm"
              disabled={empty}
              onClick={() => {
                setSeq((n) => n + 1)
                setFormOpen(true)
              }}
            >
              <Users />
              {t('campaign.notConverted.createSegment')}
            </Button>
            <Button type="button" variant="outline" size="sm" disabled={empty} loading={exporting} onClick={doExport}>
              <FileSpreadsheet />
              {t('campaign.notConverted.export')}
            </Button>
          </div>
        )}
      </CardContent>
      {manage && <SegmentDialog key={seq} open={formOpen} onOpenChange={setFormOpen} c={c} count={s.notConverted} />}
    </Card>
  )
}

function SegmentDialog({ open, onOpenChange, c, count }: { open: boolean; onOpenChange: (o: boolean) => void; c: CampaignDetail; count: number }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const create = useCreateNotConvertedSegment(c.id)
  const [name, setName] = React.useState(() => t('campaign.notConverted.defaultName', { code: c.code }))
  const [description, setDescription] = React.useState('')
  const [nameErr, setNameErr] = React.useState<string | null>(null)
  const action = t('notify.action.segmentCreate')

  const submit = () => {
    const n = name.trim()
    if (!n) {
      setNameErr(t('segment.nameRequired'))
      return
    }
    create.mutate(
      { name: n, description: description.trim() || undefined },
      {
        onSuccess: (seg) => {
          notifyOk(action, seg.name)
          onOpenChange(false)
          navigate(`/segments/${seg.id}`)
        },
        onError: (e) => {
          if (e instanceof ApiError) {
            const msg = e.errors.find((x) => x.field === 'name')?.message
            if (msg) setNameErr(msg)
          }
          notifyFail(action, e)
        },
      },
    )
  }

  return (
    <FormDialog
      open={open}
      onOpenChange={onOpenChange}
      title={t('campaign.notConverted.createSegment')}
      description={t('campaign.notConverted.dialogDesc', { n: fmtNumber(count) })}
      submitLabel={t('campaign.notConverted.createSubmit')}
      loading={create.isPending}
      onSubmit={submit}
    >
      <Field label={t('campaign.notConverted.name')} htmlFor="nc-name" required error={nameErr}>
        <Input
          id="nc-name"
          value={name}
          maxLength={120}
          onChange={(e) => {
            setName(e.target.value)
            setNameErr(null)
          }}
        />
      </Field>
      <Field label={t('campaign.notConverted.description')} htmlFor="nc-desc" hint={t('campaign.notConverted.descriptionHint')}>
        <Textarea id="nc-desc" rows={2} value={description} maxLength={500} onChange={(e) => setDescription(e.target.value)} />
      </Field>
    </FormDialog>
  )
}

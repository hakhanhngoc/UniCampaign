import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Check, X } from 'lucide-react'
import type { CampaignDetail } from '@/api/types'
import { Field } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Textarea } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/misc'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { fmtDateTime } from '@/lib/format'
import { cn } from '@/lib/utils'
import { useCampaign } from './api'
import { describeFrame, loadSchedule } from './schedule'

export type ReviewDecision = 'approve' | 'reject'

/**
 * Cặp nút Từ chối / Duyệt dùng chung mọi màn có duyệt chiến dịch (bảng Phê duyệt, ngăn xem trước, Dashboard):
 * Từ chối = đỏ nhạt + X, Duyệt = xanh nhạt + ✓. `own`: người tạo không tự duyệt (BE vẫn 403 SELF_APPROVAL_FORBIDDEN).
 * `labelClassName` để ẩn chữ khi chỗ hẹp (chỉ còn icon, tên nút vẫn đọc được qua aria-label).
 */
export function ReviewButtons({
  own,
  size,
  labelClassName,
  className,
  onDecide,
}: {
  own: boolean
  size?: 'sm' | 'default'
  labelClassName?: string
  className?: string
  onDecide: (d: ReviewDecision) => void
}) {
  const { t } = useTranslation()
  return (
    <div className={cn('flex justify-end', size === 'sm' ? 'gap-1.5' : 'gap-2', className)} title={own ? t('approval.selfNote') : undefined}>
      <Button size={size} variant="danger-soft" aria-label={t('approval.reject')} disabled={own} onClick={() => onDecide('reject')}>
        <X />
        <span className={labelClassName}>{t('approval.reject')}</span>
      </Button>
      <Button size={size} variant="success-soft" aria-label={t('approval.approve')} disabled={own} onClick={() => onDecide('approve')}>
        <Check />
        <span className={labelClassName}>{t('approval.approve')}</span>
      </Button>
    </div>
  )
}

/**
 * Hộp xác nhận duyệt / từ chối dùng chung: từ chối bắt buộc nhập lý do. Lý do nằm trong phần thân nên tự xoá khi đóng hộp.
 * Duyệt: tải chi tiết chiến dịch (`campaignId`, dùng chung cache với ngăn xem trước) để hiện tiêu đề và lịch chạy theo kiểu lịch
 * Ngay bây giờ / Theo lịch / Theo chu kỳ.
 */
export function ReviewDialog({
  decision,
  campaignId,
  name,
  loading,
  onClose,
  onConfirm,
}: {
  decision: ReviewDecision | null
  campaignId?: number | null
  /** Tên chiến dịch, hiện trước mô tả */
  name?: string
  loading?: boolean
  onClose: () => void
  onConfirm: (reason?: string) => void
}) {
  // Giữ nội dung lần mở gần nhất để hộp không trống đi trong lúc hiệu ứng đóng
  const [shown, setShown] = React.useState(decision ? { decision, name, campaignId } : null)
  if (decision && (decision !== shown?.decision || name !== shown?.name || campaignId !== shown?.campaignId)) setShown({ decision, name, campaignId })
  return (
    <Dialog open={!!decision} onOpenChange={(o) => !o && onClose()}>
      <DialogContent className={shown?.decision === 'approve' ? 'max-w-lg' : 'max-w-md'}>
        {shown && <ReviewBody decision={shown.decision} campaignId={shown.campaignId ?? null} name={shown.name} loading={loading} onClose={onClose} onConfirm={onConfirm} />}
      </DialogContent>
    </Dialog>
  )
}

function ReviewBody({
  decision,
  campaignId,
  name,
  loading,
  onClose,
  onConfirm,
}: {
  decision: ReviewDecision
  campaignId: number | null
  name?: string
  loading?: boolean
  onClose: () => void
  onConfirm: (reason?: string) => void
}) {
  const { t } = useTranslation()
  const [reason, setReason] = React.useState('')
  const approve = decision === 'approve'
  const campaign = useCampaign(approve ? campaignId : null)
  const c = approve ? campaign.data : undefined
  const pending = approve && campaignId != null && campaign.isLoading
  const byType: Partial<Record<string, { title: string; desc: string }>> = {
    NOW: { title: t('approval.confirm.nowTitle'), desc: t('approval.confirm.nowDesc') },
    ONCE: { title: t('approval.confirm.onceTitle'), desc: t('approval.confirm.onceDesc') },
    RECURRING: { title: t('approval.confirm.recurringTitle'), desc: t('approval.confirm.recurringDesc') },
  }
  // Lịch tương đối (chiến dịch kế thừa) chỉ duyệt qua gói chuỗi — không có câu riêng ở popup duyệt lẻ
  const copy =
    (c && byType[c.schedule.type]) ||
    (approve ? { title: t('approval.approveTitle'), desc: t('approval.approveDesc') } : { title: t('approval.rejectTitle'), desc: t('approval.rejectDesc') })
  return (
    <>
      <DialogHeader>
        <DialogTitle>{copy.title}</DialogTitle>
        <DialogDescription>{name ? `${name} — ${copy.desc}` : copy.desc}</DialogDescription>
      </DialogHeader>
      {pending && <Skeleton className="h-28 w-full" data-testid="approve-schedule-loading" />}
      {c && <ApproveSchedule c={c} />}
      {!approve && (
        <Field label={t('approval.reason')} required>
          <Textarea rows={3} value={reason} onChange={(e) => setReason(e.target.value)} autoFocus />
        </Field>
      )}
      <DialogFooter>
        <Button variant="outline" onClick={onClose}>
          {t('common.cancel')}
        </Button>
        <Button variant={approve ? 'success' : 'destructive'} loading={loading} disabled={pending || (!approve && !reason.trim())} onClick={() => onConfirm(approve ? undefined : reason.trim())}>
          {!loading && (approve ? <Check /> : <X />)}
          {approve ? t('approval.approve') : t('approval.reject')}
        </Button>
      </DialogFooter>
    </>
  )
}

/**
 * Lịch chạy trong popup Duyệt. Khớp BE (`CampaignService.approve`): Ngay bây giờ, chưa có giờ bắt đầu hoặc đã tới giờ bắt đầu
 * thì chạy ngay sau khi duyệt; còn lại chuyển sang Chờ lịch chạy.
 */
function ApproveSchedule({ c }: { c: CampaignDetail }) {
  const { t } = useTranslation()
  const [now] = React.useState(() => Date.now())
  const s = loadSchedule(c.schedule)
  const start = c.startAt ?? s.startAt
  const end = c.endAt ?? s.endAt
  const startsNow = s.type === 'NOW' || !start || new Date(start).getTime() <= now
  const rows: [string, React.ReactNode][] = [
    [t('approval.confirm.runType'), t(`campaign.wizard.schedule.${s.type}`)],
    [t('approval.confirm.start'), s.type === 'NOW' ? t('approval.confirm.startOnApprove') : fmtDateTime(start)],
    [t('approval.confirm.end'), end ? fmtDateTime(end) : t('approval.confirm.noEnd')],
  ]
  if (s.type === 'RECURRING') {
    rows.push([
      t('approval.confirm.frames'),
      <ul className="space-y-0.5">
        {(s.frames ?? []).map((f, i) => (
          <li key={i}>{describeFrame(f, !!s.advanced, t)}</li>
        ))}
      </ul>,
    ])
  }
  if (s.silentHours?.enabled) rows.push([t('campaign.wizard.silent'), `${s.silentHours.from}–${s.silentHours.to}`])
  return (
    <div className="rounded-lg border bg-muted/40 p-3 text-sm" data-testid="approve-schedule" data-schedule-type={s.type}>
      <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1.5">
        {rows.map(([k, v]) => (
          <React.Fragment key={k}>
            <dt className="text-muted-foreground">{k}</dt>
            <dd className="font-medium">{v}</dd>
          </React.Fragment>
        ))}
      </dl>
      {s.type !== 'NOW' && (
        <p className="mt-2.5 border-t pt-2.5 text-muted-foreground" data-testid="approve-schedule-note">
          {startsNow
            ? t('approval.confirm.startsNow')
            : t('approval.confirm.startsLater', { status: t('campaignStatus.SCHEDULED'), time: fmtDateTime(start) })}
        </p>
      )}
    </div>
  )
}

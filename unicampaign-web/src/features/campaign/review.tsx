import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Check, X } from 'lucide-react'
import { Field } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Textarea } from '@/components/ui/input'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { cn } from '@/lib/utils'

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

/** Hộp xác nhận duyệt / từ chối dùng chung: từ chối bắt buộc nhập lý do. Lý do nằm trong phần thân nên tự xoá khi đóng hộp. */
export function ReviewDialog({
  decision,
  name,
  loading,
  onClose,
  onConfirm,
}: {
  decision: ReviewDecision | null
  /** Tên chiến dịch, hiện trước mô tả */
  name?: string
  loading?: boolean
  onClose: () => void
  onConfirm: (reason?: string) => void
}) {
  // Giữ nội dung lần mở gần nhất để hộp không trống đi trong lúc hiệu ứng đóng
  const [shown, setShown] = React.useState(decision ? { decision, name } : null)
  if (decision && (decision !== shown?.decision || name !== shown?.name)) setShown({ decision, name })
  return (
    <Dialog open={!!decision} onOpenChange={(o) => !o && onClose()}>
      <DialogContent className="max-w-md">
        {shown && <ReviewBody decision={shown.decision} name={shown.name} loading={loading} onClose={onClose} onConfirm={onConfirm} />}
      </DialogContent>
    </Dialog>
  )
}

function ReviewBody({ decision, name, loading, onClose, onConfirm }: { decision: ReviewDecision; name?: string; loading?: boolean; onClose: () => void; onConfirm: (reason?: string) => void }) {
  const { t } = useTranslation()
  const [reason, setReason] = React.useState('')
  const approve = decision === 'approve'
  const desc = approve ? t('approval.approveDesc') : t('approval.rejectDesc')
  return (
    <>
      <DialogHeader>
        <DialogTitle>{approve ? t('approval.approveTitle') : t('approval.rejectTitle')}</DialogTitle>
        <DialogDescription>{name ? `${name} — ${desc}` : desc}</DialogDescription>
      </DialogHeader>
      {!approve && (
        <Field label={t('approval.reason')} required>
          <Textarea rows={3} value={reason} onChange={(e) => setReason(e.target.value)} autoFocus />
        </Field>
      )}
      <DialogFooter>
        <Button variant="outline" onClick={onClose}>
          {t('common.cancel')}
        </Button>
        <Button variant={approve ? 'success' : 'destructive'} loading={loading} disabled={!approve && !reason.trim()} onClick={() => onConfirm(approve ? undefined : reason.trim())}>
          {!loading && (approve ? <Check /> : <X />)}
          {approve ? t('approval.approve') : t('approval.reject')}
        </Button>
      </DialogFooter>
    </>
  )
}

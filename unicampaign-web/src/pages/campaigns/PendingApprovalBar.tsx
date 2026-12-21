import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { CheckCircle2 } from 'lucide-react'
import type { CampaignDetail } from '@/api/types'
import { useReviewCampaign } from '@/features/campaign/api'
import { useCan } from '@/features/auth/permissions'
import { useIsOwnCampaign } from '@/features/campaign/selfApproval'
import { ReviewButtons, ReviewDialog, type ReviewDecision } from '@/features/campaign/review'
import { notifyFail, notifyOk } from '@/lib/notify'
import { ChainPackageButton } from '@/pages/approvals/ApprovalsPage'

/**
 * Dải "chờ phê duyệt" trên trang chi tiết chiến dịch. Người có CAMPAIGN_APPROVE duyệt / từ chối ngay tại đây (cùng nút và hộp
 * xác nhận với màn Phê duyệt); người tạo không tự duyệt (nút khoá + ghi chú, BE vẫn 403). Chiến dịch thuộc gói duyệt chuỗi thì
 * mở gói ở màn Phê duyệt, vì chuỗi được duyệt cả gói.
 */
export function PendingApprovalBar({ c }: { c: CampaignDetail }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const canApprove = useCan()('CAMPAIGN_APPROVE')
  const isOwn = useIsOwnCampaign()
  const review = useReviewCampaign()
  const [decision, setDecision] = React.useState<ReviewDecision | null>(null)
  const own = isOwn(c.createdBy)
  const chainRoot = c.chain?.approvalPackageId ? c.chain.rootId : null

  const confirm = (reason?: string) => {
    if (!decision) return
    const action = decision === 'approve' ? t('notify.action.campaignApprove') : t('notify.action.campaignReject')
    review.mutate(
      { id: c.id, decision, reason },
      {
        onSuccess: (r) => {
          notifyOk(action, r.name)
          setDecision(null)
        },
        onError: (e) => notifyFail(action, e),
      },
    )
  }

  return (
    <div className="mb-6 flex flex-wrap items-center gap-3 rounded-xl border border-warning/25 bg-warning-soft px-4 py-3 text-sm">
      <CheckCircle2 className="size-4 shrink-0 text-warning" />
      <div className="min-w-0 flex-1 basis-64">
        {t('campaign.detail.pendingNote')}
        {canApprove && !own && chainRoot == null && <span className="block text-xs text-muted-foreground">{t('campaign.detail.reviewHere')}</span>}
        {canApprove && own && <span className="block text-xs text-muted-foreground">{t('approval.selfNote')}</span>}
        {canApprove && chainRoot != null && <span className="block text-xs text-muted-foreground">{t('chain.approval.badge')}</span>}
      </div>
      {canApprove &&
        (chainRoot != null ? (
          <ChainPackageButton size="sm" onOpen={() => navigate(`/approvals?chain=${chainRoot}`)} />
        ) : (
          <ReviewButtons size="sm" own={own} onDecide={setDecision} />
        ))}
      <ReviewDialog decision={decision} campaignId={c.id} name={c.name} loading={review.isPending} onClose={() => setDecision(null)} onConfirm={confirm} />
    </div>
  )
}

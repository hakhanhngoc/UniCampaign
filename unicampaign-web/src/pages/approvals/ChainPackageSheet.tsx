import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { AlertTriangle, Check, ExternalLink, Layers, X } from 'lucide-react'
import { ApiError } from '@/api/client'
import type { ChainPackageMember } from '@/api/types'
import { useChainPackage, useReviewChain } from '@/features/campaign/api'
import { useIsOwnCampaign } from '@/features/campaign/selfApproval'
import { ChainRoleBadge, InheritTag } from '@/features/campaign/chainUi'
import { ConfirmDialog, Field, FormDialog } from '@/components/common/dialogs'
import { CampaignStatusBadge, ChannelChips } from '@/components/common/status'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogDescription, DialogTitle, SheetContent } from '@/components/ui/dialog'
import { Textarea } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/misc'
import { fmtDateTime, fmtKip, fmtNumber } from '@/lib/format'
import { notifyFail, notifyOk } from '@/lib/notify'
import { cn } from '@/lib/utils'

/**
 * Ngăn "Gói duyệt chuỗi" (đặc tả mục 11.1): mọi chiến dịch của chuỗi theo thứ tự cây (thụt lề theo độ sâu), lần chạy đầu
 * dự kiến, cảnh báo chiến dịch không còn lần chạy khả thi. Chỉ duyệt / từ chối cả gói; gói đổi trong lúc xem → 409
 * CHAIN_CHANGED, tải lại gói. Người tạo bất kỳ chiến dịch nào trong gói không duyệt được (trừ SUPER_ADMIN, BE kiểm lại).
 */
export function ChainPackageSheet({ rootId, onClose }: { rootId: number | null; onClose: () => void }) {
  const { t } = useTranslation()
  return (
    <Dialog open={rootId != null} onOpenChange={(o) => !o && onClose()}>
      <SheetContent className="max-w-2xl">
        <DialogTitle className="sr-only">{t('chain.approval.title')}</DialogTitle>
        <DialogDescription className="sr-only">{t('chain.approval.desc')}</DialogDescription>
        {rootId != null && <PackageBody rootId={rootId} onDone={onClose} />}
      </SheetContent>
    </Dialog>
  )
}

function PackageBody({ rootId, onDone }: { rootId: number; onDone: () => void }) {
  const { t } = useTranslation()
  const pkg = useChainPackage(rootId)
  const review = useReviewChain()
  const isOwn = useIsOwnCampaign()
  const [ask, setAsk] = React.useState<null | 'approve' | 'reject'>(null)
  const [reason, setReason] = React.useState('')

  if (pkg.isLoading || !pkg.data) return <Skeleton className="m-6 h-96" />
  const { members, warnings, packageId } = pkg.data
  const root = members[0]?.campaign
  const own = members.some((m) => isOwn(m.campaign.createdBy))
  const updated = members.some((m) => m.campaign.chain?.packageUpdated)

  const decide = (decision: 'approve' | 'reject') => {
    const action = decision === 'approve' ? t('notify.action.chainApprove') : t('notify.action.chainReject')
    review.mutate(
      { rootId, decision, packageId, reason: decision === 'reject' ? reason.trim() : undefined },
      {
        onSuccess: () => {
          notifyOk(action, root?.name)
          setAsk(null)
          onDone()
        },
        onError: (e) => {
          setAsk(null)
          // Gói vừa đổi (sửa / rút / gửi lại): danh sách được tải lại (invalidate ['approvals']) để xem lại trước khi duyệt
          notifyFail(action, e instanceof ApiError && e.statusCode === 'CHAIN_CHANGED' ? t('chain.approval.changed') : e)
        },
      },
    )
  }

  return (
    <>
      <div className="border-b px-6 py-5 pr-12">
        <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
          <Layers className="size-4" />
          {t('chain.approval.members', { n: members.length })}
          {updated && <Badge variant="info">{t('chain.updated')}</Badge>}
        </div>
        <h2 className="mt-1.5 text-lg font-semibold">{t('chain.approval.title')}</h2>
        <p className="mt-1 text-sm text-muted-foreground">{t('chain.approval.desc')}</p>
      </div>

      <div className="flex-1 overflow-y-auto px-6 py-5 scrollbar-thin">
        {warnings.length > 0 && (
          <p role="alert" className="mb-4 flex items-start gap-2 rounded-lg border border-warning/30 bg-warning-soft px-3 py-2.5 text-sm">
            <AlertTriangle className="mt-0.5 size-4 shrink-0 text-warning" />
            {t('chain.approval.warning', { list: warnings.join(', ') })}
          </p>
        )}
        <ol className="grid gap-2" aria-label={t('chain.approval.title')}>
          {members.map((m) => (
            <MemberRow key={m.campaign.id} m={m} />
          ))}
        </ol>
      </div>

      <div className="flex flex-wrap items-center gap-2 border-t px-6 py-4">
        {own && <p className="mr-auto max-w-xs text-xs text-muted-foreground">{t('chain.approval.self')}</p>}
        <div className="ml-auto flex gap-2" title={own ? t('chain.approval.self') : undefined}>
          <Button variant="danger-soft" disabled={own || review.isPending} onClick={() => setAsk('reject')}>
            <X />
            {t('chain.approval.reject')}
          </Button>
          <Button variant="success-soft" disabled={own || review.isPending} onClick={() => setAsk('approve')}>
            <Check />
            {t('chain.approval.approve')}
          </Button>
        </div>
      </div>

      <ConfirmDialog
        open={ask === 'approve'}
        onOpenChange={(o) => !o && setAsk(null)}
        title={t('chain.approval.approveTitle')}
        description={t('chain.approval.approveDesc')}
        confirmLabel={t('chain.approval.approve')}
        loading={review.isPending}
        onConfirm={() => decide('approve')}
      />
      <FormDialog
        open={ask === 'reject'}
        onOpenChange={(o) => {
          if (!o) {
            setAsk(null)
            setReason('')
          }
        }}
        title={t('chain.approval.rejectTitle')}
        description={t('chain.approval.rejectDesc')}
        submitLabel={t('chain.approval.reject')}
        loading={review.isPending}
        onSubmit={() => reason.trim() && decide('reject')}
      >
        <Field label={t('approval.reason')} required>
          <Textarea rows={3} value={reason} onChange={(e) => setReason(e.target.value)} autoFocus />
        </Field>
      </FormDialog>
    </>
  )
}

/** Một chiến dịch của gói: thụt lề theo độ sâu, đường nối bên trái cho chiến dịch kế thừa. */
function MemberRow({ m }: { m: ChainPackageMember }) {
  const { t } = useTranslation()
  const c = m.campaign
  const inherited = m.depth > 0
  // Gốc chạy theo lịch của chính nó (BE chỉ tính lần chạy đầu cho chiến dịch kế thừa)
  const firstRun = inherited
    ? m.firstRunAt
      ? fmtDateTime(m.firstRunAt)
      : '—'
    : c.schedule.type === 'NOW'
      ? t('campaign.wizard.schedule.NOW')
      : fmtDateTime(c.startAt ?? c.schedule.startAt)
  return (
    <li style={{ paddingLeft: Math.min(m.depth, 6) * 20 }} className="relative">
      {inherited && <span aria-hidden className="absolute top-0 bottom-1/2 w-3 rounded-bl-md border-b border-l border-border" style={{ left: Math.min(m.depth, 6) * 20 - 12 }} />}
      <div className={cn('rounded-xl border p-3.5', !inherited && 'bg-accent/40', !m.feasible && 'border-warning/50')}>
        <div className="flex flex-wrap items-center gap-2">
          <ChainRoleBadge role={inherited ? 'INHERITED' : 'ROOT'} />
          <Badge variant={c.mode === 'TEST' ? 'info' : 'brand'}>{t(`campaign.mode.${c.mode}`)}</Badge>
          {inherited && <InheritTag type={c.inheritType} />}
          <CampaignStatusBadge status={c.status} className="ml-auto" />
        </div>
        <div className="mt-2 flex min-w-0 items-baseline gap-2">
          <Link to={`/campaigns/${c.id}`} target="_blank" className="min-w-0 truncate font-medium hover:text-brand-600 hover:underline">
            {c.name}
          </Link>
          <span className="shrink-0 font-mono text-xs text-muted-foreground">{c.code}</span>
          <ExternalLink className="size-3 shrink-0 text-muted-foreground" aria-hidden />
        </div>
        <dl className="mt-2 grid grid-cols-2 gap-x-4 gap-y-1.5 text-xs sm:grid-cols-3">
          <div className="min-w-0">
            <dt className="text-muted-foreground">{t('campaign.col.segment')}</dt>
            <dd className="truncate font-medium">{inherited ? t('chain.lockedAtRun') : `${c.segmentName ?? '—'} · ${fmtNumber(c.targetCount)}`}</dd>
          </div>
          <div>
            <dt className="text-muted-foreground">{t('chain.approval.firstRun')}</dt>
            <dd className={cn('font-medium tabular', !m.feasible && 'text-warning')}>{m.feasible ? firstRun : t('chain.approval.infeasible')}</dd>
          </div>
          <div>
            <dt className="text-muted-foreground">{t('campaign.wizard.expectedCost')}</dt>
            <dd className="font-medium tabular">{fmtKip(c.expectedCost)}</dd>
          </div>
        </dl>
        <ChannelChips className="mt-2" channels={c.channels} />
        <p className="mt-1.5 text-xs text-muted-foreground">{t('campaign.by', { who: c.createdBy })}</p>
      </div>
    </li>
  )
}

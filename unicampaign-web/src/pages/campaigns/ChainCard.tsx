import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { ArrowRight, GitBranch, Network } from 'lucide-react'
import type { CampaignDetail, CampaignLite } from '@/api/types'
import { ChainRoleBadge, InheritTag, NeedsReviewTag } from '@/features/campaign/chainUi'
import { CampaignStatusBadge } from '@/components/common/status'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'

/**
 * Thẻ "Chuỗi kế thừa" ở Chi tiết chiến dịch (đặc tả mục 7.3, 11.2): gốc thì nói rõ thao tác áp dụng cho cả chuỗi; chiến dịch
 * kế thừa thì nêu nguồn, gốc, đối tượng kế thừa và nhắc tạm dừng / dừng thực hiện ở gốc. Có lối tắt về cây chuỗi trong nhóm.
 */
export function ChainCard({ c }: { c: CampaignDetail }) {
  const { t } = useTranslation()
  const chain = c.chain
  if (!chain || chain.role === 'INDEPENDENT') return null
  const root = chain.role === 'ROOT'
  const groupLink = c.groupId != null ? `/campaigns/groups/${c.groupId}?view=tree&highlight=${c.id}` : null
  const ref = (x: CampaignLite | null) =>
    x ? (
      <span className="inline-flex min-w-0 flex-wrap items-center gap-2">
        <Link to={`/campaigns/${x.id}`} className="min-w-0 truncate font-medium text-link hover:underline">
          {x.name}
        </Link>
        <span className="font-mono text-xs text-muted-foreground">{x.code}</span>
        <CampaignStatusBadge status={x.status} />
      </span>
    ) : (
      '—'
    )
  return (
    <section aria-label={t('chain.detail.title')} className="mb-6 rounded-xl border bg-card p-4 shadow-xs md:p-5" data-testid="chain-card">
      <div className="flex flex-wrap items-center gap-2">
        <GitBranch className="size-4 text-brand-600" />
        <h2 className="text-sm font-semibold">{t('chain.detail.title')}</h2>
        <ChainRoleBadge role={chain.role} />
        <Badge variant="neutral">{t('chain.size', { n: chain.chainSize })}</Badge>
        {chain.packageUpdated && <Badge variant="info">{t('chain.updated')}</Badge>}
        {chain.needsReview && <NeedsReviewTag reasons={chain.needsReviewReasons} />}
        {groupLink && (
          <Button variant="ghost" size="sm" className="ml-auto" asChild>
            <Link to={groupLink}>
              <Network />
              {t('chain.detail.openGroup')}
            </Link>
          </Button>
        )}
      </div>

      {root ? (
        <p className="mt-2 text-sm text-muted-foreground">{t('chain.detail.rootNote', { n: chain.chainSize })}</p>
      ) : (
        <>
          <dl className="mt-3 grid gap-x-8 gap-y-3 text-sm md:grid-cols-3">
            <div className="min-w-0">
              <dt className="text-xs text-muted-foreground">{t('chain.detail.source')}</dt>
              <dd className="mt-1">{ref(c.parentCampaign)}</dd>
            </div>
            <div className="min-w-0">
              <dt className="text-xs text-muted-foreground">{t('chain.detail.root')}</dt>
              <dd className="mt-1">{ref(c.rootCampaign)}</dd>
            </div>
            <div>
              <dt className="text-xs text-muted-foreground">{t('chain.detail.inherit')}</dt>
              <dd className="mt-1">
                <InheritTag type={c.inheritType} />
              </dd>
            </div>
          </dl>
          <div className="mt-3 flex flex-wrap items-center gap-3 rounded-lg bg-muted/60 px-3 py-2 text-[13px] text-muted-foreground">
            {t('chain.detail.childNote')}
            {c.rootCampaign && (
              <Link to={`/campaigns/${c.rootCampaign.id}`} className="inline-flex items-center gap-1 font-medium text-link hover:underline">
                {t('chain.detail.openRoot')}
                <ArrowRight className="size-3.5" />
              </Link>
            )}
          </div>
        </>
      )}
    </section>
  )
}

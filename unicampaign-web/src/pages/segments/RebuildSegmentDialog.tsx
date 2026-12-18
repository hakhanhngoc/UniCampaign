import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Calculator, Code } from 'lucide-react'
import type { SegmentCondition } from '@/api/types'
import { useEstimateSegment, useSegmentAttributes } from '@/features/campaign/api'
import { ConditionRows, SqlPreview } from '@/components/common/ConditionEditor'
import { isComplete } from '@/lib/conditions'
import { fmtNumber } from '@/lib/format'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { SnapshotSourceNote } from './SnapshotSourceNote'

/**
 * "Sửa điều kiện & tạo lại" tệp QUERY thất bại (SRS BR-12.2): sửa điều kiện đã lưu rồi dựng lại tại chỗ, không tạo tệp mới.
 * Chỉ mount khi mở, nên điều kiện luôn lấy lại từ tệp.
 */
export function RebuildSegmentDialog({
  open,
  onOpenChange,
  initial,
  loading,
  onSubmit,
}: {
  open: boolean
  onOpenChange: (o: boolean) => void
  initial: SegmentCondition[]
  loading: boolean
  onSubmit: (conditions: SegmentCondition[]) => void
}) {
  const { t } = useTranslation()
  const attrs = useSegmentAttributes()
  const estimate = useEstimateSegment()
  const [conds, setConds] = React.useState<SegmentCondition[]>(() =>
    initial.length ? initial : [{ field: 'act_status', operator: 'EQ', value: '00', join: 'AND' }],
  )
  const [showSql, setShowSql] = React.useState(false)
  const [err, setErr] = React.useState<string | null>(null)

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-3xl">
        <DialogHeader>
          <DialogTitle>{t('segment.rebuildEdit')}</DialogTitle>
          <DialogDescription>{t('segment.rebuildEditDesc')}</DialogDescription>
        </DialogHeader>
        <div className="rounded-xl border bg-muted/30 p-3">
          <SnapshotSourceNote />
          <ConditionRows
            conditions={conds}
            onChange={(c) => {
              setConds(c)
              setErr(null)
              estimate.reset()
            }}
            attributes={attrs.data}
            addDefault={{ field: 'g_volume', operator: 'GT', value: '', join: 'AND' }}
            toolbar={
              <>
                {estimate.data && (
                  <span className="text-sm">
                    {t('segment.estimated')}: <b className="tabular">{fmtNumber(estimate.data.estimatedCount)}</b>
                  </span>
                )}
                <Button variant={showSql ? 'soft' : 'ghost'} size="sm" aria-pressed={showSql} aria-controls="rebuild-sql" onClick={() => setShowSql((v) => !v)}>
                  <Code />
                  {t('segment.viewSql')}
                </Button>
                <Button variant="outline" size="sm" loading={estimate.isPending} onClick={() => estimate.mutate(conds)}>
                  <Calculator />
                  {t('segment.estimate')}
                </Button>
              </>
            }
          />
        </div>
        {showSql && <SqlPreview id="rebuild-sql" scope="segment" conditions={conds} />}
        {err && <p className="rounded-lg border border-danger/20 bg-danger-soft px-3 py-2 text-sm text-danger">{err}</p>}
        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)} disabled={loading}>
            {t('common.cancel')}
          </Button>
          <Button
            loading={loading}
            onClick={() => {
              if (!conds.length || !conds.every(isComplete)) return setErr(t('segment.condInvalid'))
              onSubmit(conds)
            }}
          >
            {t('segment.rebuild')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}

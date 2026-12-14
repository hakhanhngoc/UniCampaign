import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { AlertTriangle, Code, Target } from 'lucide-react'
import type { SegmentCondition } from '@/api/types'
import { useJourneyAttributes } from '@/features/campaign/api'
import { ConditionRows, SqlPreview } from '@/components/common/ConditionEditor'
import { Button } from '@/components/ui/button'

/**
 * "Điều kiện đạt mục tiêu" của chế độ tự động theo OCS: thuê bao thoả các điều kiện này trong thời gian ghi nhận
 * được tính là đã chuyển đổi (vd. đã đăng ký gói 10K6S kể từ khi vào hành trình). Trống = chưa đo được tự động.
 */
export function GoalConditions({ conditions, onChange }: { conditions: SegmentCondition[]; onChange: (c: SegmentCondition[]) => void }) {
  const { t } = useTranslation()
  const attrs = useJourneyAttributes()
  const [showSql, setShowSql] = React.useState(false)
  return (
    <div className="rounded-xl border bg-muted/30 p-3">
      <div className="mb-1 flex items-center gap-2 px-1 text-sm font-medium">
        <Target className="size-4 text-brand-600" />
        {t('campaign.wizard.goalConditions')}
      </div>
      <p className="mb-3 px-1 text-xs text-muted-foreground">{t('campaign.wizard.goalConditionsHint')}</p>
      {conditions.length === 0 && (
        <p className="mb-3 flex items-start gap-2 rounded-lg border border-warning/25 bg-warning-soft/70 px-3 py-2 text-xs">
          <AlertTriangle className="mt-px size-3.5 shrink-0 text-warning" />
          {t('campaign.wizard.goalNoCondition')}
        </p>
      )}
      <ConditionRows
        conditions={conditions}
        onChange={onChange}
        attributes={attrs.data}
        minRows={0}
        addDefault={{ field: 'vas_registered', operator: 'EQ', value: '', join: 'AND' }}
        toolbar={
          conditions.length > 0 && (
            <Button variant={showSql ? 'soft' : 'ghost'} size="sm" aria-pressed={showSql} aria-controls="goal-sql" onClick={() => setShowSql((v) => !v)}>
              <Code />
              {t('segment.viewSql')}
            </Button>
          )
        }
      />
      {showSql && conditions.length > 0 && <SqlPreview id="goal-sql" scope="journey" conditions={conditions} />}
    </div>
  )
}

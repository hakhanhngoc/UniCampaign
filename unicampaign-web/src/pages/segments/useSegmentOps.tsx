import * as React from 'react'
import { useTranslation } from 'react-i18next'
import type { Segment, SegmentCondition } from '@/api/types'
import { useSegmentTransition } from '@/features/campaign/api'
import { useCan } from '@/features/auth/permissions'
import { notifyFail, notifyOk } from '@/lib/notify'
import { RebuildSegmentDialog } from './RebuildSegmentDialog'

type Op = 'archive' | 'unarchive' | 'rebuild'

/**
 * Thao tác vòng đời tệp khách hàng theo quyền SEGMENT_MANAGE và trạng thái (SRS UC-10 dòng 9, UC-12):
 * Lưu trữ (BE tính `archivable`), Khôi phục (ARCHIVED), Tạo lại (tệp QUERY / phép trừ tệp / tệp BCCS3 FAILED), Sửa điều kiện &
 * tạo lại (chỉ tệp QUERY — phép trừ tệp dựng lại theo tệp A / B đã lưu, tệp BCCS3 nạp lại theo request BCCS3 đã lưu).
 */
export function useSegmentOps(s: Pick<Segment, 'id' | 'name' | 'type' | 'status' | 'archivable' | 'conditions'>) {
  const { t } = useTranslation()
  const can = useCan()('SEGMENT_MANAGE')
  const mut = useSegmentTransition()
  const [editing, setEditing] = React.useState(false)
  const ops = {
    archive: can && s.archivable,
    unarchive: can && s.status === 'ARCHIVED',
    rebuild: can && s.status === 'FAILED' && (s.type === 'QUERY' || s.type === 'SUBTRACT' || s.type === 'AUDIENCE'),
    rebuildEdit: can && s.status === 'FAILED' && s.type === 'QUERY',
  }
  const label: Record<Op, string> = {
    archive: t('notify.action.segmentArchive'),
    unarchive: t('notify.action.segmentUnarchive'),
    rebuild: t('notify.action.segmentRebuild'),
  }
  const run = (op: Op, conditions?: SegmentCondition[], onDone?: () => void) =>
    mut.mutate(
      { id: s.id, op, conditions },
      {
        onSuccess: (r) => {
          notifyOk(label[op], op === 'rebuild' ? t('segment.rebuildStarted', { name: r.name }) : r.name)
          onDone?.()
        },
        onError: (e) => notifyFail(label[op], e),
      },
    )
  const dialogs = editing && (
    <RebuildSegmentDialog
      open
      onOpenChange={setEditing}
      initial={s.conditions}
      loading={mut.isPending}
      onSubmit={(conditions) => run('rebuild', conditions, () => setEditing(false))}
    />
  )
  return { ops, run, editConditions: () => setEditing(true), dialogs, pending: mut.isPending }
}

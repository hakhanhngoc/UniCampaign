import { useTranslation } from 'react-i18next'
import { Database, TriangleAlert } from 'lucide-react'
import { useSubscriberSnapshot } from '@/features/campaign/api'
import { fmtDate, fmtNumber } from '@/lib/format'

/**
 * Dòng nguồn dữ liệu trên khung điều kiện tệp Từ thuộc tính: ngày ảnh chụp thuê bao mới nhất mà ước tính / dựng tệp đọc.
 * Chưa có ngày nào → cảnh báo (mọi ước tính ra 0 cho tới khi SUPER_ADMIN tải lên hoặc đồng bộ dữ liệu thuê bao).
 */
export function SnapshotSourceNote() {
  const { t } = useTranslation()
  const q = useSubscriberSnapshot()
  if (q.isLoading) return <div className="mb-2 h-4" />
  if (q.data && !q.data.day)
    return (
      <p className="mb-2 flex items-start gap-1.5 px-1 text-xs text-warning">
        <TriangleAlert className="mt-px size-3.5 shrink-0" />
        {t('segment.noSnapshot')}
      </p>
    )
  return (
    <p className="mb-2 flex items-start gap-1.5 px-1 text-xs text-muted-foreground">
      <Database className="mt-px size-3.5 shrink-0" />
      {q.data?.day ? t('segment.sourceNoteDay', { day: fmtDate(q.data.day), count: fmtNumber(q.data.rowCount) }) : t('segment.sourceNote')}
    </p>
  )
}

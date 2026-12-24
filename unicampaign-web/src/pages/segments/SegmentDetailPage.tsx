import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useParams } from 'react-router-dom'
import { AlertTriangle, Archive, ArchiveRestore, FilePenLine, Loader2, RotateCcw, UsersRound } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { SegmentMember } from '@/api/types'
import { useSegment, useSegmentMembers } from '@/features/campaign/api'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SegmentStatusBadge } from '@/components/common/status'
import { EmptyState } from '@/components/common/EmptyState'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/misc'
import { fmtDate, fmtDateTime, fmtNumber } from '@/lib/format'
import { SEGMENT_ICON } from './SegmentsPage'
import { useSegmentOps } from './useSegmentOps'

export default function SegmentDetailPage() {
  const { t } = useTranslation()
  const { id } = useParams()
  const sid = Number(id)
  const seg = useSegment(Number.isFinite(sid) ? sid : null)
  const [page, setPage] = React.useState(0)
  const members = useSegmentMembers(seg.data?.status === 'READY' ? sid : null, page)
  const s = seg.data
  const { ops, run, editConditions, dialogs, pending } = useSegmentOps(
    s ?? { id: sid, name: '', type: 'QUERY', status: 'BUILDING', archivable: false, conditions: [] },
  )

  if (seg.isLoading) return <Skeleton className="h-96 rounded-xl" />
  if (!s) return <EmptyState icon={<UsersRound />} title={t('status.notFoundTitle')} />
  const Icon = SEGMENT_ICON[s.type]

  const attrKeys = Object.keys(members.data?.items[0]?.attributes ?? {})
  const columns: Column<SegmentMember>[] = [
    { key: 'phone', header: t('segment.phone'), width: '144px', cell: (m) => <div className="truncate font-mono text-[13px]" title={m.phone}>{m.phone}</div> },
    // tệp không có thuộc tính (import / phép trừ): Recipient key lấp phần còn lại — bảng fixed mà mọi cột đều có width thì phần dư chia cả cho cột STT
    { key: 'key', header: 'Recipient key', width: attrKeys.length ? '208px' : undefined, cell: (m) => <div className="truncate font-mono text-xs text-muted-foreground" title={m.recipientKey}>{m.recipientKey}</div> },
    ...attrKeys.map((k) => ({
      key: k,
      header: t(`attr.${k}`, { defaultValue: k }),
      cell: (m: SegmentMember) => {
        const v = m.attributes[k] == null ? '—' : String(m.attributes[k])
        return (
          <div className="truncate text-[13px]" title={v}>
            {v}
          </div>
        )
      },
    })),
  ]

  // Nút theo quyền SEGMENT_MANAGE + trạng thái (SRS UC-12 màn hình dòng 1)
  const rebuildButtons = ops.rebuild && (
    <>
      {ops.rebuildEdit && (
        <Button variant="outline" onClick={editConditions} disabled={pending}>
          <FilePenLine />
          {t('segment.rebuildEdit')}
        </Button>
      )}
      <Button onClick={() => run('rebuild')} loading={pending}>
        <RotateCcw />
        {t('segment.rebuild')}
      </Button>
    </>
  )
  const unarchiveButton = ops.unarchive && (
    <Button onClick={() => run('unarchive')} loading={pending}>
      <ArchiveRestore />
      {t('segment.unarchive')}
    </Button>
  )

  return (
    <>
      <PageHeader
        crumbs={[{ label: t('nav.segments'), to: '/segments' }, { label: s.name }]}
        icon={<Icon />}
        title={s.name}
        description={<span className="flex items-center gap-2"><SegmentStatusBadge status={s.status} /><Badge variant="outline">{t(`segmentType.${s.type}`)}</Badge>{s.description}</span>}
        actions={
          (ops.rebuild || ops.archive || ops.unarchive) && (
            <>
              {rebuildButtons}
              {ops.archive && (
                <Button variant="outline" onClick={() => run('archive')} loading={pending}>
                  <Archive />
                  {t('segment.archive')}
                </Button>
              )}
              {unarchiveButton}
            </>
          )
        }
      />
      <div className="grid gap-6 xl:grid-cols-[340px_1fr]">
        <Card className="h-fit">
          <CardHeader>
            <CardTitle>{t('segment.info')}</CardTitle>
          </CardHeader>
          <CardContent className="grid gap-4 text-sm">
            <div className="rounded-xl bg-accent px-4 py-3">
              <div className="text-xs text-accent-foreground/80">{t('segment.count')}</div>
              <div className="text-[26px] font-semibold text-accent-foreground tabular">{s.status === 'BUILDING' ? <Loader2 className="my-1 size-6 animate-spin" /> : fmtNumber(s.totalUsers)}</div>
            </div>
            {[
              [t('segment.source'), s.source],
              [t('segment.usedBy'), t('segment.usedByN', { n: s.referencedBy })],
              [t('common.createdAt'), `${fmtDateTime(s.createdAt)} · ${s.createdBy}`],
              ...(s.fileName ? [[t('segment.file'), s.fileName]] : []),
              // tệp Từ thuộc tính: ngày ảnh chụp thuê bao dùng khi dựng lần gần nhất
              ...(s.snapshotDay ? [[t('segment.snapshotDay'), fmtDate(s.snapshotDay)]] : []),
            ].map(([k, v]) => (
              <div key={k}>
                <div className="text-xs text-muted-foreground">{k}</div>
                <div className="mt-0.5">{v}</div>
              </div>
            ))}
            {s.status === 'FAILED' && (
              <div className="rounded-lg border border-danger/25 bg-danger-soft px-3 py-2">
                <div className="text-xs font-medium text-danger">{t('segment.failedReason')}</div>
                <div className="mt-0.5 break-words text-foreground/90">{s.errorMessage || t('segment.failedNoReason')}</div>
              </div>
            )}
            {s.importStats && (
              <div>
                <div className="mb-1.5 text-xs text-muted-foreground">{t('segment.importStats')}</div>
                <dl className="grid grid-cols-2 gap-x-4 gap-y-1 rounded-lg border bg-muted/40 px-3 py-2">
                  {(
                    [
                      [t('segment.importRows'), s.importStats.totalRows, ''],
                      [t('segment.importValid'), s.importStats.valid, 'text-success'],
                      [t('segment.importDuplicate'), s.importStats.duplicate, ''],
                      [t('segment.importInvalid'), s.importStats.invalid, s.importStats.invalid > 0 ? 'text-danger' : ''],
                      [t('segment.importFiltered'), s.importStats.filtered ?? 0, (s.importStats.filtered ?? 0) > 0 ? 'text-warning' : ''],
                    ] as const
                  ).map(([k, n, tone]) => (
                    <React.Fragment key={k}>
                      <dt className="text-muted-foreground">{k}</dt>
                      <dd className={`text-right font-medium tabular ${tone}`}>{fmtNumber(n)}</dd>
                    </React.Fragment>
                  ))}
                </dl>
              </div>
            )}
            {s.subtract && (
              <div data-testid="segment-subtract">
                <div className="mb-2 text-xs text-muted-foreground">{t('segment.subtract.formula')}</div>
                <div className="grid gap-1.5 rounded-lg border bg-muted/40 px-3 py-2 text-[13px]">
                  <div>
                    <span className="mr-1.5 font-semibold text-brand-600">A</span>
                    {s.subtract.baseName}
                  </div>
                  {s.subtract.excludes.map((b) => (
                    <div key={b.id}>
                      <span className="mr-1.5 font-semibold text-danger">−</span>
                      {b.name}
                    </div>
                  ))}
                </div>
                <p className="mt-1.5 text-xs text-muted-foreground">{t('segment.subtract.snapshotNote')}</p>
              </div>
            )}
            {s.audience && (
              <div data-testid="segment-audience">
                <div className="mb-2 text-xs text-muted-foreground">{t('segment.aud.request')}</div>
                <div className="grid gap-1.5 rounded-lg border bg-muted/40 px-3 py-2 font-mono text-xs">
                  <div>
                    <span className="mr-1.5 font-sans text-muted-foreground">{t('segment.aud.step.table')}:</span>
                    {s.audience.tableName}
                  </div>
                  <div>
                    <span className="mr-1.5 font-sans text-muted-foreground">{t('segment.aud.colPhone')}:</span>
                    {s.audience.selectedColumns.find((c) => c.targetField === 'PHONE')?.columnName ?? '—'}
                  </div>
                  {s.audience.conditions.map((c, i) => (
                    <div key={i}>
                      {i > 0 && <span className="mr-1.5 font-semibold text-brand-600">{s.audience!.conditions[i - 1].logicalOperator ?? 'AND'}</span>}
                      {c.columnName} <span className="text-muted-foreground">{t(`audienceOp.${c.operator}`)}</span> {c.value}
                    </div>
                  ))}
                </div>
              </div>
            )}
            {s.conditions.length > 0 && (
              <div>
                <div className="mb-2 text-xs text-muted-foreground">{t('segment.conditions')}</div>
                <ul className="grid gap-1.5">
                  {s.conditions.map((c, i) => (
                    <li key={i} className="rounded-lg border bg-muted/40 px-3 py-2 font-mono text-xs">
                      {i > 0 && <span className="mr-1.5 font-semibold text-brand-600">{c.join}</span>}
                      {c.field} <span className="text-muted-foreground">{t(`op.${c.operator}`)}</span> {c.operator !== 'IS_NULL' && (c.operator === 'BETWEEN' ? `${c.value} – ${c.valueTo}` : c.value)}
                    </li>
                  ))}
                </ul>
              </div>
            )}
          </CardContent>
        </Card>
        <div>
          <h3 className="mb-3 text-[15px] font-semibold">{t('segment.members')}</h3>
          {s.status === 'FAILED' ? (
            <Card>
              <EmptyState
                icon={<AlertTriangle className="text-danger" />}
                title={t('segment.failedTitle')}
                description={t('segment.failedDesc')}
                action={rebuildButtons ? <div className="flex flex-wrap justify-center gap-2">{rebuildButtons}</div> : undefined}
              />
            </Card>
          ) : s.status === 'ARCHIVED' ? (
            <Card>
              <EmptyState icon={<Archive />} title={t('segment.archivedTitle')} description={t('segment.archivedDesc')} action={unarchiveButton || undefined} />
            </Card>
          ) : s.status !== 'READY' ? (
            <Card>
              <EmptyState icon={s.status === 'BUILDING' ? <Loader2 className="animate-spin" /> : <UsersRound />} title={t('segment.notReady')} description={t('segment.notReadyDesc')} />
            </Card>
          ) : (
            <DataTable fixed minWidth={`${56 + 144 + 208 + attrKeys.length * 136}px`} dense columns={columns} rows={members.data?.items} rowKey={(m) => m.recipientKey} loading={members.isLoading} error={members.isError ? errorMessage(members.error) : undefined} meta={members.data?.meta} onPageChange={setPage} />
          )}
        </div>
      </div>
      {dialogs}
    </>
  )
}

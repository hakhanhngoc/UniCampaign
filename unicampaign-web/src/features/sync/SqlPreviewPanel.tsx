import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { AlertTriangle, CheckCircle2, Code2, Info, Loader2, RefreshCw, Table2, Wand2, XCircle } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { SyncColumnInfo, SyncSqlPreview } from '@/api/types'
import { ConfirmDialog } from '@/components/common/dialogs'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'
import { useCreateTargetTable, useSyncSqlPreview } from './api'
import { SqlBlock, StrategyBadge } from './components'

/**
 * Xem trước SQL (không nạp): BE đọc metadata cột của câu SELECT trên nguồn → câu INSERT, câu dọn theo cách nạp,
 * ánh xạ cột với bảng đích và DDL tạo bảng khi bảng đích chưa có. Chỉ gọi khi người dùng bấm (cần kết nối nguồn).
 */
export function SqlPreviewPanel({ processId, targetTable, disabled, disabledReason }: { processId: number; targetTable: string; disabled?: boolean; disabledReason?: string }) {
  const { t } = useTranslation()
  const [requested, setRequested] = React.useState(false)
  const q = useSyncSqlPreview(processId, requested)
  const shown = requested || q.data != null
  return (
    <Card>
      <CardHeader>
        <div className="flex items-start gap-3">
          <span className="grid size-9 shrink-0 place-items-center rounded-lg bg-muted text-muted-foreground">
            <Code2 className="size-4" />
          </span>
          <div>
            <CardTitle>{t('sync.preview.title')}</CardTitle>
            <CardDescription>{t('sync.preview.desc')}</CardDescription>
          </div>
        </div>
        {shown ? (
          <Button size="sm" variant="outline" onClick={() => q.refetch()} disabled={q.isFetching || disabled}>
            <RefreshCw className={cn(q.isFetching && 'animate-spin')} />
            {t('sync.preview.refresh')}
          </Button>
        ) : (
          <Button size="sm" variant="outline" onClick={() => setRequested(true)} disabled={disabled} title={disabled ? disabledReason : undefined}>
            <Code2 />
            {t('sync.preview.load')}
          </Button>
        )}
      </CardHeader>
      <CardContent className="pt-4">
        {!shown ? (
          <p className="text-[13px] text-muted-foreground">{disabled && disabledReason ? disabledReason : t('sync.preview.hint')}</p>
        ) : q.isLoading ? (
          <p className="flex items-center gap-2 py-4 text-sm text-muted-foreground">
            <Loader2 className="size-4 animate-spin" />
            {t('sync.preview.connecting')}
          </p>
        ) : q.isError && !q.data ? (
          <div className="grid gap-2 rounded-xl border border-danger/30 bg-danger-soft p-4 text-sm text-danger">
            <span className="flex items-start gap-2 font-medium">
              <XCircle className="mt-0.5 size-4 shrink-0" />
              {t('sync.preview.error')}
            </span>
            <span className="break-words whitespace-pre-wrap">{errorMessage(q.error)}</span>
          </div>
        ) : q.data ? (
          <PreviewBody data={q.data} processId={processId} targetTable={targetTable} />
        ) : null}
      </CardContent>
    </Card>
  )
}

function PreviewBody({ data, processId, targetTable }: { data: SyncSqlPreview; processId: number; targetTable: string }) {
  const { t } = useTranslation()
  const create = useCreateTargetTable()
  const [confirmOpen, setConfirmOpen] = React.useState(false)
  const source = data.mapping.filter((c) => !c.meta)
  // DAY_PARTITION (ảnh chụp thuê bao): cột không có trong bảng (thông tin định danh…) được bỏ qua, không phải lỗi
  const skipMissing = data.strategy === 'DAY_PARTITION'
  const missing = data.targetExists ? data.mapping.filter((c) => c.existsInTarget === false) : []
  return (
    <div className="grid gap-5">
      <div className="flex flex-wrap items-center gap-2 text-[13px] text-muted-foreground">
        <StrategyBadge strategy={data.strategy} />
        <span>·</span>
        <span>{t('sync.preview.colCount', { count: source.length })}</span>
        <span>·</span>
        <code className="font-mono text-foreground">{targetTable}</code>
      </div>

      {data.targetExists ? (
        missing.length > 0 && skipMissing ? (
          <p className="flex items-start gap-2 rounded-xl border border-info/30 bg-info-soft p-3 text-sm text-info">
            <Info className="mt-0.5 size-4 shrink-0" />
            {t('sync.preview.skippedCols', { cols: missing.map((c) => c.name).join(', ') })}
          </p>
        ) : missing.length > 0 ? (
          <p className="flex items-start gap-2 rounded-xl border border-danger/30 bg-danger-soft p-3 text-sm text-danger">
            <XCircle className="mt-0.5 size-4 shrink-0" />
            {t('sync.preview.missingCols', { cols: missing.map((c) => c.name).join(', ') })}
          </p>
        ) : (
          <p className="flex items-start gap-2 rounded-xl border border-success/30 bg-success-soft p-3 text-sm text-success">
            <CheckCircle2 className="mt-0.5 size-4 shrink-0" />
            {t('sync.preview.targetOk', { table: targetTable })}
          </p>
        )
      ) : (
        <div className="grid gap-3 rounded-xl border border-warning/30 bg-warning-soft p-4">
          <div className="flex flex-wrap items-start gap-3">
            <AlertTriangle className="mt-0.5 size-4 shrink-0 text-warning" />
            <div className="min-w-0 flex-1 text-sm text-warning">
              <div className="font-medium">{t('sync.preview.targetMissing', { table: targetTable })}</div>
              <div className="mt-0.5 text-xs">{data.canCreateTarget ? t('sync.preview.targetMissingHint') : data.cannotCreateReason}</div>
            </div>
            {data.canCreateTarget && (
              <Button size="sm" onClick={() => setConfirmOpen(true)} loading={create.isPending}>
                <Wand2 />
                {t('sync.preview.createTable')}
              </Button>
            )}
          </div>
          <SqlBlock title={t('sync.preview.ddl')} sql={data.createTableDdl} className="text-foreground" />
        </div>
      )}

      <MappingTable mapping={data.mapping} targetExists={data.targetExists} skipMissing={skipMissing} />

      <div className="grid gap-4 lg:grid-cols-2">
        <SqlBlock title={t('sync.preview.cleanupSql')} sql={data.cleanupSql} />
        <SqlBlock title={t('sync.preview.insertSql')} sql={data.insertSql} />
      </div>

      <ConfirmDialog
        open={confirmOpen}
        onOpenChange={setConfirmOpen}
        title={t('sync.preview.createTitle', { table: targetTable })}
        description={t('sync.preview.createDesc')}
        confirmLabel={t('sync.preview.createTable')}
        loading={create.isPending}
        onConfirm={() =>
          create.mutate(processId, {
            onSuccess: () => {
              notifyOk(t('notify.action.tableCreate'), targetTable)
              setConfirmOpen(false)
            },
            onError: (e) => {
              notifyFail(t('notify.action.tableCreate'), e)
              setConfirmOpen(false)
            },
          })
        }
      />
    </div>
  )
}

function MappingTable({ mapping, targetExists, skipMissing }: { mapping: SyncColumnInfo[]; targetExists: boolean; skipMissing: boolean }) {
  const { t } = useTranslation()
  return (
    <div className="grid gap-1.5">
      <span className="flex items-center gap-1.5 text-xs font-medium text-muted-foreground">
        <Table2 className="size-3.5" />
        {t('sync.preview.mapping')}
      </span>
      <div className="overflow-x-auto rounded-xl border scrollbar-thin">
        <table className="w-full text-[13px]">
          <thead>
            <tr className="border-b bg-muted/50 text-xs text-muted-foreground">
              <th className="w-10 px-3 py-2 text-right font-medium">#</th>
              <th className="px-3 py-2 text-left font-medium">{t('sync.preview.column')}</th>
              <th className="px-3 py-2 text-left font-medium">{t('sync.preview.type')}</th>
              <th className="px-3 py-2 text-left font-medium">{t('sync.preview.inTarget')}</th>
            </tr>
          </thead>
          <tbody>
            {mapping.map((c, i) => (
              <tr key={`${c.name}-${i}`} className={cn('border-b last:border-0', c.existsInTarget === false && (skipMissing ? 'text-muted-foreground' : 'bg-danger-soft/60'), c.meta && 'bg-muted/30')}>
                <td className="px-3 py-1.5 text-right text-muted-foreground tabular">{i + 1}</td>
                <td className="px-3 py-1.5 font-mono">
                  {c.name}
                  {c.meta && (
                    <Badge variant="neutral" className="ml-2" title={t('sync.preview.metaTitle')}>
                      {t('sync.preview.meta')}
                    </Badge>
                  )}
                </td>
                <td className="px-3 py-1.5 font-mono text-muted-foreground">{c.typeLabel}</td>
                <td className="px-3 py-1.5">
                  {c.existsInTarget === true ? (
                    <Badge variant="success">
                      <CheckCircle2 />
                      {t('sync.preview.exists')}
                    </Badge>
                  ) : c.existsInTarget === false && skipMissing ? (
                    <Badge variant="neutral">{t('sync.preview.skipped')}</Badge>
                  ) : c.existsInTarget === false ? (
                    <Badge variant="danger">
                      <XCircle />
                      {t('sync.preview.missing')}
                    </Badge>
                  ) : (
                    <span className="text-xs text-muted-foreground">{targetExists ? '—' : t('sync.preview.willCreate')}</span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}

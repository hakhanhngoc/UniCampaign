import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { format } from 'date-fns'
import { CalendarCheck2, CalendarClock, Database, Info, UploadCloud, Users } from 'lucide-react'
import { errorMessage } from '@/api/client'
import type { SubscriberDataDay, SubscriberImportResult } from '@/api/types'
import { useImportSubscriberData, useSubscriberData } from '@/features/subscriber/api'
import { DataTable, type Column } from '@/components/common/DataTable'
import { EmptyState } from '@/components/common/EmptyState'
import { PageHeader } from '@/components/common/PageHeader'
import { StatCard } from '@/components/common/StatCard'
import { Field } from '@/components/common/dialogs'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { fmtDate, fmtDateTime, fmtNumber } from '@/lib/format'
import { notifyFail, notifyOk } from '@/lib/notify'
import { cn } from '@/lib/utils'
import { Bccs3SourceCard } from './Bccs3SourceCard'

/** Giới hạn multipart của BE (spring.servlet.multipart.max-file-size) — file lớn hơn nén .csv.gz. */
const MAX_BYTES = 10 * 1024 * 1024

/**
 * Dữ liệu thuê bao (SUPER_ADMIN): ảnh chụp thuê bao theo ngày mà tệp khách hàng Từ thuộc tính đọc. Nạp bằng tiến trình
 * đồng bộ (cách nạp DAY_PARTITION) hoặc tải file CSV ở đây; chỉ giữ số ngày gần nhất theo cấu hình máy chủ. Cùng trang: kết nối
 * BCCS3 Audience API — nguồn dữ liệu thứ hai của tệp khách hàng (tệp "Từ BCCS3").
 */
export default function SubscriberDataPage() {
  const { t } = useTranslation()
  const q = useSubscriberData()
  const latest = q.data?.days[0]

  const columns: Column<SubscriberDataDay>[] = [
    {
      key: 'day',
      header: t('subscriberData.col.day'),
      width: '200px',
      cell: (d) => (
        <span className="flex min-w-0 items-center gap-2">
          <span className="truncate font-medium tabular">{fmtDate(d.day)}</span>
          {d.day === q.data?.latestDay && <Badge variant="success" className="shrink-0">{t('subscriberData.inUse')}</Badge>}
        </span>
      ),
    },
    { key: 'rows', header: t('subscriberData.col.rows'), align: 'right', width: '120px', cell: (d) => <span className="tabular">{fmtNumber(d.rowCount)}</span> },
    {
      key: 'skipped',
      header: t('subscriberData.col.skipped'),
      align: 'right',
      width: '120px',
      headerClassName: 'whitespace-normal',
      cell: (d) => <span className={cn('tabular', d.skippedRows > 0 ? 'text-warning' : 'text-muted-foreground')}>{fmtNumber(d.skippedRows)}</span>,
    },
    {
      key: 'source',
      header: t('subscriberData.col.source'),
      headerClassName: 'whitespace-normal',
      cell: (d) => (
        <span className="flex min-w-0 items-center gap-2">
          <Badge variant={d.source === 'SYNC' ? 'info' : 'neutral'} className="shrink-0">{t(`subscriberData.source.${d.source}`)}</Badge>
          {d.sourceRef && (
            <span className="min-w-0 truncate text-muted-foreground" title={d.sourceRef}>
              {d.sourceRef}
            </span>
          )}
        </span>
      ),
    },
    { key: 'loadedAt', header: t('subscriberData.col.loadedAt'), width: '168px', cell: (d) => <div className="truncate tabular">{fmtDateTime(d.loadedAt)}</div> },
    {
      key: 'loadedBy',
      header: t('subscriberData.col.loadedBy'),
      width: '160px',
      cell: (d) => (
        <div className="truncate" title={d.loadedBy ?? undefined}>
          {d.loadedBy ?? '—'}
        </div>
      ),
    },
  ]

  return (
    <>
      <PageHeader icon={<Database />} title={t('nav.subscriberData')} description={t('subscriberData.desc')} />

      <div className="grid gap-5">
        <div className="grid gap-4 sm:grid-cols-3">
          <StatCard
            label={t('subscriberData.stat.latestDay')}
            icon={<CalendarCheck2 />}
            loading={q.isLoading}
            value={q.data?.latestDay ? fmtDate(q.data.latestDay) : t('subscriberData.none')}
            hint={t('subscriberData.stat.latestDayHint')}
          />
          <StatCard label={t('subscriberData.stat.rows')} icon={<Users />} loading={q.isLoading} value={latest ? fmtNumber(latest.rowCount) : '—'} />
          <StatCard
            label={t('subscriberData.stat.retention')}
            icon={<CalendarClock />}
            loading={q.isLoading}
            value={q.data ? t('subscriberData.days', { count: q.data.retentionDays }) : '—'}
            hint={t('subscriberData.stat.retentionHint')}
          />
        </div>

        <UploadCard />

        <Bccs3SourceCard />

        <Card>
          <CardHeader>
            <div>
              <CardTitle>{t('subscriberData.daysTitle')}</CardTitle>
              <CardDescription>{t('subscriberData.daysDesc')}</CardDescription>
            </div>
          </CardHeader>
          <CardContent>
            <DataTable
              fixed
              minWidth="920px"
              columns={columns}
              rows={q.data?.days}
              rowKey={(d) => d.day}
              loading={q.isLoading}
              error={q.isError ? errorMessage(q.error) : undefined}
              numbered={false}
              empty={
                <EmptyState
                  icon={<Database />}
                  title={t('subscriberData.emptyTitle')}
                  description={t('subscriberData.emptyDesc')}
                  action={
                    <Button asChild variant="outline">
                      <Link to="/admin/sync/processes/new">{t('subscriberData.createSync')}</Link>
                    </Button>
                  }
                />
              }
            />
          </CardContent>
        </Card>
      </div>
    </>
  )
}

function UploadCard() {
  const { t } = useTranslation()
  const upload = useImportSubscriberData()
  const [file, setFile] = React.useState<File | null>(null)
  const [day, setDay] = React.useState('')
  const [drag, setDrag] = React.useState(false)
  const [result, setResult] = React.useState<SubscriberImportResult | null>(null)
  const [today] = React.useState(() => format(new Date(), 'yyyy-MM-dd'))   // giờ máy người dùng, không phải UTC
  const action = t('notify.action.subscriberImport')

  const pick = (f: File | undefined) => {
    if (!f) return
    const name = f.name.toLowerCase()
    if (!name.endsWith('.csv') && !name.endsWith('.csv.gz')) {
      notifyFail(action, t('subscriberData.fileType'))
      return
    }
    if (f.size > MAX_BYTES) {
      notifyFail(action, t('subscriberData.tooLarge'))
      return
    }
    setFile(f)
    setResult(null)
  }

  const submit = () => {
    if (!file) return
    upload.mutate(
      { file, day: day || undefined },
      {
        onSuccess: (r) => {
          setResult(r)
          setFile(null)
          notifyOk(action, t('subscriberData.uploaded', { rows: fmtNumber(r.rows), days: r.days.map((d) => fmtDate(d.day)).join(', ') }))
        },
        onError: (e) => notifyFail(action, e),
      },
    )
  }

  return (
    <Card>
      <CardHeader>
        <div>
          <CardTitle>{t('subscriberData.uploadTitle')}</CardTitle>
          <CardDescription>{t('subscriberData.uploadDesc')}</CardDescription>
        </div>
      </CardHeader>
      <CardContent className="grid gap-4">
        <label
          onDragOver={(e) => {
            e.preventDefault()
            setDrag(true)
          }}
          onDragLeave={() => setDrag(false)}
          onDrop={(e) => {
            e.preventDefault()
            setDrag(false)
            pick(e.dataTransfer.files[0])
          }}
          className={cn('flex cursor-pointer flex-col items-center justify-center gap-2 rounded-xl border-2 border-dashed px-6 py-8 text-center transition', drag ? 'border-brand-500 bg-accent' : 'hover:border-brand-300 hover:bg-muted/40')}
        >
          <UploadCloud className="size-8 text-brand-500" />
          <span className="text-sm font-medium">{file ? `${file.name} · ${fmtNumber(file.size / 1024 / 1024, 1)} MB` : t('subscriberData.dropFile')}</span>
          <span className="text-xs text-muted-foreground">{t('subscriberData.fileRule')}</span>
          <input
            type="file"
            accept=".csv,.gz"
            className="sr-only"
            onChange={(e) => {
              pick(e.target.files?.[0])
              e.target.value = ''
            }}
          />
        </label>
        <div className="flex flex-wrap items-end gap-3">
          <Field label={t('subscriberData.day')} hint={t('subscriberData.dayHint')} htmlFor="sd-day" className="w-full sm:w-72">
            <Input id="sd-day" type="date" max={today} value={day} onChange={(e) => setDay(e.target.value)} />
          </Field>
          <Button className="sm:mb-6" disabled={!file} loading={upload.isPending} onClick={submit}>
            <UploadCloud />
            {t('subscriberData.upload')}
          </Button>
        </div>
        {upload.isPending && <p className="text-xs text-muted-foreground">{t('subscriberData.uploading')}</p>}
        {result && <ResultPanel result={result} />}
      </CardContent>
    </Card>
  )
}

function ResultPanel({ result }: { result: SubscriberImportResult }) {
  const { t } = useTranslation()
  return (
    <div className="grid gap-2 rounded-xl border border-success/30 bg-success-soft p-4 text-sm">
      <p className="font-medium text-success">{t('subscriberData.result', { file: result.fileName, rows: fmtNumber(result.rows), skipped: fmtNumber(result.skipped) })}</p>
      <ul className="grid gap-1 text-[13px]">
        {result.days.map((d) => (
          <li key={d.day} className="tabular">
            {t('subscriberData.resultDay', { day: fmtDate(d.day), rows: fmtNumber(d.rows), skipped: fmtNumber(d.skipped) })}
          </li>
        ))}
      </ul>
      {result.ignoredColumns.length > 0 && (
        <p className="flex items-start gap-1.5 text-xs text-muted-foreground">
          <Info className="mt-px size-3.5 shrink-0" />
          <span>
            {t('subscriberData.ignored', { count: result.ignoredColumns.length })} <code className="font-mono break-words">{result.ignoredColumns.join(', ')}</code>
          </span>
        </p>
      )}
      {result.pruned.length > 0 && (
        <p className="text-xs text-muted-foreground">{t('subscriberData.pruned', { days: result.pruned.map(fmtDate).join(', ') })}</p>
      )}
    </div>
  )
}

import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { toast } from 'sonner'
import { CheckCircle2, CircleDashed, PlugZap, Save, XCircle } from 'lucide-react'
import { ApiError } from '@/api/client'
import type { Bccs3Source, Bccs3SourceInput } from '@/api/types'
import { useBccs3Source, useSaveBccs3Source, useTestBccs3Connection } from '@/features/campaign/api'
import { Field } from '@/components/common/dialogs'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Skeleton, Switch } from '@/components/ui/misc'
import { fmtDateTime } from '@/lib/format'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'

/** Form giữ số dạng chuỗi để ô nhập trống được. */
interface Form {
  baseUrl: string
  apiKey: string
  connectTimeoutSeconds: string
  readTimeoutSeconds: string
  streamIdleSeconds: string
  enabled: boolean
}

const fromServer = (s: Bccs3Source): Form => ({
  baseUrl: s.baseUrl ?? '',
  apiKey: '',
  connectTimeoutSeconds: String(s.connectTimeoutSeconds),
  readTimeoutSeconds: String(s.readTimeoutSeconds),
  streamIdleSeconds: String(s.streamIdleSeconds),
  enabled: s.enabled,
})

const numOrNull = (s: string) => (s.trim() === '' ? null : Number(s))

const toInput = (f: Form): Bccs3SourceInput => ({
  baseUrl: f.baseUrl.trim(),
  apiKey: f.apiKey,
  connectTimeoutSeconds: numOrNull(f.connectTimeoutSeconds),
  readTimeoutSeconds: numOrNull(f.readTimeoutSeconds),
  streamIdleSeconds: numOrNull(f.streamIdleSeconds),
  enabled: f.enabled,
})

const fieldErrors = (e: unknown) => (e instanceof ApiError && e.errors.length ? Object.fromEntries(e.errors.map((x) => [x.field, x.message])) : {})

/**
 * Kết nối BCCS3 Audience API — nguồn tạo tệp khách hàng "Từ BCCS3" ("Tài liệu API tích hợp"): địa chỉ (gồm prefix), API key
 * (mã hoá khi lưu, không trả về), thời gian chờ, bật / tắt; Kiểm tra kết nối = đọc danh sách bảng (GET catalog/tables).
 */
export function Bccs3SourceCard() {
  const { t } = useTranslation()
  const query = useBccs3Source()
  const save = useSaveBccs3Source()
  const test = useTestBccs3Connection()
  // Bản chỉnh sửa cục bộ; null = đang hiển thị đúng dữ liệu server
  const [edit, setEdit] = React.useState<Form | null>(null)
  const [errors, setErrors] = React.useState<Record<string, string>>({})

  const data = query.data
  if (!data) {
    return (
      <Card>
        <CardContent className="pt-6">
          <Skeleton className="h-64" />
        </CardContent>
      </Card>
    )
  }

  const form = edit ?? fromServer(data)
  const set = (patch: Partial<Form>) => setEdit({ ...form, ...patch })
  const dirty = edit !== null
  const err = (f: string) => errors[f] ?? null
  const canTest = data.configured && !dirty
  const testHint = !data.configured ? t('bccs3.testHintNotConfigured') : dirty ? t('bccs3.testHintDirty') : null
  const last = data.lastTest

  const onSave = (e: React.FormEvent) => {
    e.preventDefault()
    setErrors({})
    save.mutate(toInput(form), {
      onSuccess: () => {
        setEdit(null)
        notifyOk(t('notify.action.bccs3Save'))
      },
      onError: (e) => {
        setErrors(fieldErrors(e))
        notifyFail(t('notify.action.bccs3Save'), e)
      },
    })
  }

  const onTest = () =>
    test.mutate(undefined, {
      onSuccess: (r) => (r.ok ? toast.success(t('sending.test.OK')) : toast.error(`${t(`sending.test.${r.code}`)}${r.detail ? ` — ${r.detail}` : ''}`)),
      onError: (e) => notifyFail(t('notify.action.testConnection'), e),
    })

  return (
    <Card>
      <CardHeader>
        <div>
          <CardTitle className="flex flex-wrap items-center gap-2">
            {t('bccs3.title')}
            {data.configured && <Badge variant={data.enabled ? 'success' : 'neutral'}>{data.enabled ? t('bccs3.on') : t('bccs3.off')}</Badge>}
          </CardTitle>
          <CardDescription>{t('bccs3.desc')}</CardDescription>
        </div>
      </CardHeader>
      <CardContent className="grid gap-5">
        <form className="grid gap-5" onSubmit={onSave}>
          <div className="grid items-start gap-4 md:grid-cols-2">
            <Field label={t('bccs3.baseUrl')} required error={err('baseUrl')} hint={t('bccs3.baseUrlHint')}>
              <Input
                type="url"
                value={form.baseUrl}
                onChange={(e) => set({ baseUrl: e.target.value })}
                placeholder="http://host:8082/api/v1/internal/bbcs3"
                className="font-mono"
                maxLength={1000}
              />
            </Field>
            <Field label={t('bccs3.apiKey')} required={!data.hasApiKey} error={err('apiKey')} hint={data.hasApiKey ? t('bccs3.apiKeyKeep') : t('bccs3.apiKeyHint')}>
              <Input
                type="password"
                autoComplete="new-password"
                value={form.apiKey}
                maxLength={256}
                placeholder={data.hasApiKey ? t('sending.conn.passwordSaved') : undefined}
                onChange={(e) => set({ apiKey: e.target.value })}
              />
            </Field>
          </div>
          <div className="grid items-start gap-4 sm:grid-cols-3">
            <Field label={t('charging.connectTimeout')} error={err('connectTimeoutSeconds')} hint={t('charging.timeoutHint')}>
              <Input type="number" inputMode="numeric" min={1} max={120} value={form.connectTimeoutSeconds} onChange={(e) => set({ connectTimeoutSeconds: e.target.value })} placeholder="10" className="tabular" />
            </Field>
            <Field label={t('charging.readTimeout')} error={err('readTimeoutSeconds')} hint={t('charging.timeoutHint')}>
              <Input type="number" inputMode="numeric" min={1} max={120} value={form.readTimeoutSeconds} onChange={(e) => set({ readTimeoutSeconds: e.target.value })} placeholder="10" className="tabular" />
            </Field>
            <Field label={t('bccs3.streamIdle')} error={err('streamIdleSeconds')} hint={t('bccs3.streamIdleHint')}>
              <Input type="number" inputMode="numeric" min={1} max={3600} value={form.streamIdleSeconds} onChange={(e) => set({ streamIdleSeconds: e.target.value })} placeholder="120" className="tabular" />
            </Field>
          </div>
          <label className="flex items-start gap-3 text-sm">
            <Switch checked={form.enabled} onCheckedChange={(v) => set({ enabled: v })} className="mt-0.5" />
            <span>
              {t('bccs3.enabled')}
              <span className="block text-xs text-muted-foreground">{t('bccs3.enabledHint')}</span>
            </span>
          </label>
          <div className="flex flex-wrap items-center gap-3 border-t pt-5">
            <Button type="submit" loading={save.isPending} disabled={!dirty && data.configured}>
              <Save />
              {t('common.save')}
            </Button>
            {dirty && (
              <Button
                type="button"
                variant="ghost"
                onClick={() => {
                  setEdit(null)
                  setErrors({})
                }}
              >
                {t('common.cancel')}
              </Button>
            )}
            {data.updatedAt && <span className="text-xs text-muted-foreground tabular">{t('charging.updated', { at: fmtDateTime(data.updatedAt), by: data.updatedBy ?? '—' })}</span>}
          </div>
        </form>

        <div className="grid gap-3 rounded-xl border bg-muted/30 p-4">
          <div className="flex flex-wrap items-center gap-3">
            <div className="min-w-0 flex-1 basis-64">
              <h4 className="text-sm font-semibold">{t('sending.conn.lastTest')}</h4>
              {last ? (
                <p className={cn('mt-1 flex items-start gap-1.5 text-sm', last.ok ? 'text-success' : 'text-danger')}>
                  {last.ok ? <CheckCircle2 className="mt-0.5 size-4 shrink-0" /> : <XCircle className="mt-0.5 size-4 shrink-0" />}
                  <span className="min-w-0 break-words">
                    {t(`sending.test.${last.code}`)}
                    {last.detail && <span className="text-muted-foreground"> — {last.detail}</span>}
                    <span className="block text-xs text-muted-foreground tabular">
                      {fmtDateTime(last.testedAt)}
                      {last.latencyMs != null && ` · ${t('sending.conn.latency', { ms: last.latencyMs })}`}
                    </span>
                  </span>
                </p>
              ) : (
                <p className="mt-1 flex items-center gap-1.5 text-sm text-muted-foreground">
                  <CircleDashed className="size-4" />
                  {t('sending.conn.neverTested')}
                </p>
              )}
            </div>
            <Button type="button" variant="outline" size="sm" onClick={onTest} disabled={!canTest} loading={test.isPending}>
              <PlugZap />
              {t('sending.conn.test')}
            </Button>
          </div>
          <p className="text-xs text-muted-foreground">{testHint ?? t('bccs3.testDesc')}</p>
        </div>
      </CardContent>
    </Card>
  )
}

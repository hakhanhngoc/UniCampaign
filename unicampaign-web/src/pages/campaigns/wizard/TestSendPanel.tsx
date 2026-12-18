import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Check, CheckCircle2, Send, XCircle } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import { useAvailableTestIsdns, useTestSend } from '@/features/campaign/api'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Badge } from '@/components/ui/badge'
import { normalizeIsdn, TEST_ISDN_MAX } from '@/lib/validation'
import type { CampaignInput } from '@/api/types'
import { cn } from '@/lib/utils'

const splitIsdns = (text: string) => text.split(/[\s,;]+/).filter(Boolean)

/**
 * Bắn tin thử ở bước Xem lại (SRS UC-06 trường 17, BR-06.17): chỉ tới số nội bộ đang bật trong whitelist do SUPER_ADMIN
 * quản lý, tối đa 10 số. Gửi nội dung đang soạn (kể cả chưa lưu): SMS gửi thật qua đầu số đã chọn, kênh khác BE báo chưa hỗ trợ. Chọn nhanh từ danh sách hoặc gõ; FE báo trước số ngoài whitelist, BE vẫn chặn (400 TEST_ISDN_NOT_ALLOWED).
 */
export function TestSendPanel({ campaignId, actionGroups }: { campaignId?: number; actionGroups: CampaignInput['actionGroups'] }) {
  const { t } = useTranslation()
  const testSend = useTestSend()
  const available = useAvailableTestIsdns()
  const [text, setText] = React.useState('')

  const tokens = splitIsdns(text)
  const allowed = React.useMemo(() => new Set((available.data ?? []).map((a) => a.isdn)), [available.data])
  // Chỉ báo trước khi đã tải được whitelist; tải lỗi thì để BE quyết định
  const outside = available.data ? tokens.filter((tk) => !allowed.has(normalizeIsdn(tk) ?? '')) : []
  const unique = [...new Map(tokens.map((tk) => [normalizeIsdn(tk) ?? tk, tk])).values()]
  const tooMany = unique.length > TEST_ISDN_MAX
  const noWhitelist = available.data?.length === 0

  const isPicked = (isdn: string) => tokens.some((tk) => normalizeIsdn(tk) === isdn)
  const togglePick = (isdn: string) => {
    const next = isPicked(isdn) ? tokens.filter((tk) => normalizeIsdn(tk) !== isdn) : [...tokens, isdn]
    setText(next.join(', '))
  }

  return (
    <div className="rounded-xl border p-5">
      <div className="flex items-center gap-2 font-medium">
        <Send className="size-4 text-brand-600" />
        {t('campaign.wizard.testSend')}
      </div>
      <p className="mt-1 text-sm text-muted-foreground">{t('campaign.wizard.testSendDesc', { max: TEST_ISDN_MAX })}</p>

      {noWhitelist ? (
        <p className="mt-3 rounded-lg bg-warning-soft px-3 py-2.5 text-sm text-warning">{t('campaign.wizard.testNoWhitelist')}</p>
      ) : (
        !!available.data?.length && (
          <div className="mt-3">
            <div className="mb-1.5 text-xs font-medium text-muted-foreground">{t('campaign.wizard.testPick')}</div>
            <div className="flex max-h-28 flex-wrap gap-1.5 overflow-y-auto scrollbar-thin">
              {available.data.map((a) => {
                const on = isPicked(a.isdn)
                return (
                  <button
                    key={a.isdn}
                    type="button"
                    aria-pressed={on}
                    onClick={() => togglePick(a.isdn)}
                    className={cn(
                      'inline-flex max-w-full items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs transition-colors focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none',
                      on ? 'border-brand-500 bg-brand-50 text-foreground dark:bg-brand-500/15' : 'hover:bg-muted',
                    )}
                  >
                    {on && <Check className="size-3.5 shrink-0 text-brand-600" />}
                    <span className="font-mono">{a.isdn}</span>
                    {a.note && <span className="truncate text-muted-foreground">· {a.note}</span>}
                  </button>
                )
              })}
            </div>
          </div>
        )
      )}

      <div className="mt-3 flex flex-col gap-2 sm:flex-row">
        <Input
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder="8562055510001, 8562055510002"
          className="font-mono"
          aria-label={t('campaign.wizard.testSend')}
          aria-invalid={tooMany || outside.length > 0}
          disabled={noWhitelist}
        />
        <Button
          variant="outline"
          loading={testSend.isPending}
          disabled={!tokens.length || tooMany || outside.length > 0 || noWhitelist}
          onClick={() =>
            testSend.mutate(
              { id: campaignId, isdns: unique, actionGroups },
              // SA vừa tắt / xoá số trong lúc đang mở wizard: tải lại whitelist để chip và cảnh báo khớp với BE
              { onError: (e) => e instanceof ApiError && e.statusCode === 'TEST_ISDN_NOT_ALLOWED' && void available.refetch() },
            )
          }
        >
          {t('campaign.wizard.sendTest')}
        </Button>
      </div>
      <div className="mt-1.5 flex flex-wrap gap-x-3 gap-y-1 text-xs">
        {tokens.length > 0 && (
          <span className={cn('tabular', tooMany ? 'text-danger' : 'text-muted-foreground')}>
            {t('campaign.wizard.testCount', { count: unique.length, max: TEST_ISDN_MAX })}
          </span>
        )}
        {tooMany && <span className="text-danger">{t('campaign.wizard.testTooMany', { max: TEST_ISDN_MAX })}</span>}
        {outside.length > 0 && (
          <span className="[overflow-wrap:anywhere] text-danger">{t('campaign.wizard.testOutside', { list: outside.join(', ') })}</span>
        )}
      </div>

      {testSend.isError && (
        <p role="alert" className="mt-3 rounded-lg border border-danger/20 bg-danger-soft px-3 py-2.5 text-sm [overflow-wrap:anywhere] text-danger">
          {errorMessage(testSend.error)}
        </p>
      )}
      {testSend.data && !testSend.isError && (
        <ul className="mt-3 grid gap-1.5 text-[13px]">
          {testSend.data.map((r, i) => (
            <li key={i} className="flex items-center gap-2">
              {r.status === 'SENT' ? <CheckCircle2 className="size-4 text-success" /> : <XCircle className="size-4 text-danger" />}
              <span className="font-mono">{r.isdn}</span>
              <Badge variant="outline">{r.channel}</Badge>
              <span className="text-muted-foreground">{r.detail}</span>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

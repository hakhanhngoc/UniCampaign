import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate } from 'react-router-dom'
import { AlertTriangle, Copy, ListTree, Pencil, Plus, Power, Send, Settings2, Webhook } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import type { UssdScript, UssdScriptDetail, UssdState } from '@/api/types'
import { USSD_PUSH_TYPES } from '@/api/types'
import { USSD_TEST_ISDN, newRequestKey, useSetUssdScriptStatus, useTestUssdScript, useUssdGateway, useUssdScript, useUssdScripts } from '@/features/ussd/api'
import { UssdPhoneMock, UssdWindows } from '@/features/ussd/components'
import { PageHeader } from '@/components/common/PageHeader'
import { DataTable, type Column } from '@/components/common/DataTable'
import { SearchInput } from '@/components/common/SearchInput'
import { EmptyState } from '@/components/common/EmptyState'
import { ConfirmDialog, Field, FormDialog } from '@/components/common/dialogs'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Dialog, DialogDescription, DialogTitle, SheetContent } from '@/components/ui/dialog'
import { Skeleton } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { notifyFail, notifyOk } from '@/lib/notify'

/**
 * Kịch bản USSD: đọc thẳng từ hệ thống USSD Push qua BE, không lưu ở UniCampaign. Đợt 2: thêm, sửa (kịch bản phải tắt),
 * bật / tắt, nhân bản — trình soạn ở UssdScriptEditorPage. Gửi thử kịch bản đang bật
 * tới đúng một số (API 09).
 */
export default function UssdScriptsPage() {
  const { t } = useTranslation()
  const gateway = useUssdGateway()
  const configured = gateway.data?.configured ?? false
  const [page, setPage] = React.useState(0)
  const [size, setSize] = React.useState(20)
  const [keyword, setKeyword] = React.useState('')
  const [status, setStatus] = React.useState('')
  const [pushType, setPushType] = React.useState('')
  const [openId, setOpenId] = React.useState<number | null>(null)

  const list = useUssdScripts(
    { keyword: keyword || undefined, status: status === '' ? undefined : Number(status), pushType: pushType === '' ? undefined : Number(pushType), page, size },
    configured,
  )
  const notConfigured = (gateway.data && !configured) || (list.error instanceof ApiError && list.error.statusCode === 'USSD_NOT_CONFIGURED')

  const columns: Column<UssdScript>[] = [
    { key: 'id', header: t('ussd.script.id'), width: '96px', cell: (s) => <span className="font-mono tabular">{s.programId}</span> },
    {
      key: 'name',
      header: t('ussd.script.name'),
      cell: (s) => (
        <span className="block truncate font-medium" title={s.name}>
          {s.name}
        </span>
      ),
    },
    { key: 'type', header: t('ussd.script.type'), width: '180px', cell: (s) => <Badge variant="outline">{t(`ussd.pushType.${s.pushType}`)}</Badge> },
    { key: 'status', header: t('common.status'), width: '120px', cell: (s) => <Badge variant={s.status === 1 ? 'success' : 'neutral'}>{t(`ussd.status.${s.status}`)}</Badge> },
    { key: 'actions', header: <span className="sr-only">{t('common.actions')}</span>, width: '168px', cell: (s) => <ScriptActions s={s} compact /> },
  ]

  return (
    <>
      <PageHeader
        icon={<ListTree />}
        title={t('nav.adminUssdScripts')}
        description={t('ussd.scripts.desc')}
        actions={
          configured && (
            <>
              <Button variant="outline" asChild>
                <Link to="/admin/ussd-webservices">
                  <Webhook /> {t('nav.adminUssdWebservices')}
                </Link>
              </Button>
              <Button asChild>
                <Link to="/admin/ussd-scripts/new">
                  <Plus /> {t('ussd.scripts.add')}
                </Link>
              </Button>
            </>
          )
        }
      />
      {gateway.isLoading ? (
        <Skeleton className="h-80" />
      ) : notConfigured ? (
        <Card>
          <EmptyState
            icon={<Settings2 />}
            title={t('ussd.scripts.notConfigured')}
            description={t('ussd.scripts.notConfiguredDesc')}
            action={
              <Button asChild>
                <Link to="/admin/sending?tab=ussd">{t('ussd.scripts.goConfigure')}</Link>
              </Button>
            }
          />
        </Card>
      ) : (
        <DataTable
          fixed
          minWidth="760px"
          toolbar={
            <>
              <SearchInput
                value={keyword}
                onChange={(v) => {
                  setKeyword(v)
                  setPage(0)
                }}
                placeholder={t('ussd.scripts.searchPh')}
              />
              <Select
                className="ml-auto w-44"
                value={pushType}
                onValueChange={(v) => {
                  setPushType(v)
                  setPage(0)
                }}
                allLabel={t('ussd.scripts.allTypes')}
                options={USSD_PUSH_TYPES.map((n) => ({ value: String(n), label: t(`ussd.pushType.${n}`) }))}
              />
              <Select
                className="w-40"
                value={status}
                onValueChange={(v) => {
                  setStatus(v)
                  setPage(0)
                }}
                allLabel={t('common.allStatus')}
                options={[1, 0].map((n) => ({ value: String(n), label: t(`ussd.status.${n}`) }))}
              />
            </>
          }
          columns={columns}
          rows={list.data?.items}
          rowKey={(s) => s.programId}
          loading={list.isLoading}
          error={list.isError ? errorMessage(list.error) : undefined}
          empty={<EmptyState icon={<ListTree />} title={t('ussd.scripts.empty')} />}
          meta={list.data?.meta}
          onPageChange={setPage}
          onPageSizeChange={(n) => {
            setSize(n)
            setPage(0)
          }}
          onRowClick={(s) => setOpenId(s.programId)}
        />
      )}
      <Dialog open={openId != null} onOpenChange={(o) => !o && setOpenId(null)}>
        <SheetContent className="max-w-3xl">{openId != null && <ScriptDetail id={openId} />}</SheetContent>
      </Dialog>
    </>
  )
}

function ScriptDetail({ id }: { id: number }) {
  const { t } = useTranslation()
  const q = useUssdScript(id)
  const s = q.data
  return (
    <div className="flex h-full min-h-0 flex-col">
      <header className="flex items-center gap-3 border-b px-6 py-5 pr-14">
        <span className="grid size-11 shrink-0 place-items-center rounded-xl bg-accent text-accent-foreground">
          <ListTree className="size-5" />
        </span>
        <div className="min-w-0 flex-1">
          <DialogTitle className="truncate">{s?.name ?? t('ussd.script.title', { id })}</DialogTitle>
          <DialogDescription className="font-mono">#{id}</DialogDescription>
        </div>
        {s && <Badge variant={s.status === 1 ? 'success' : 'neutral'}>{t(`ussd.status.${s.status}`)}</Badge>}
      </header>
      {s && (
        <div className="flex flex-wrap gap-2 border-b px-6 py-3">
          <ScriptActions s={s} />
        </div>
      )}
      <div className="min-h-0 flex-1 overflow-y-auto px-6 py-5 scrollbar-thin">
        {q.isLoading ? (
          <Skeleton className="h-96" />
        ) : q.isError ? (
          <p className="text-sm text-danger">{errorMessage(q.error)}</p>
        ) : s ? (
          <ScriptBody s={s} />
        ) : null}
      </div>
    </div>
  )
}

function ScriptBody({ s }: { s: UssdScriptDetail }) {
  const { t } = useTranslation()
  const byId = new Map<number, UssdState>(s.states.map((st) => [st.stateId, st]))
  const stepName = (stateId: number | null) => {
    if (stateId == null) return '—'
    const st = byId.get(stateId)
    return st ? `${st.name} (#${stateId})` : `#${stateId}`
  }
  return (
    <div className="grid gap-6">
      <section className="grid gap-5 sm:grid-cols-[1fr_auto]">
        <div className="grid content-start gap-4">
          <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-2 text-sm">
            <dt className="text-muted-foreground">{t('ussd.script.id')}</dt>
            <dd className="font-mono">{s.programId}</dd>
            <dt className="text-muted-foreground">{t('ussd.script.name')}</dt>
            <dd className="break-words">{s.name}</dd>
            <dt className="text-muted-foreground">{t('ussd.script.type')}</dt>
            <dd>{t(`ussd.pushType.${s.pushType}`)}</dd>
            <dt className="text-muted-foreground">{t('common.status')}</dt>
            <dd>{t(`ussd.status.${s.status}`)}</dd>
          </dl>
          <div>
            <h4 className="mb-2 text-sm font-semibold">{t('ussd.script.windows')}</h4>
            <UssdWindows windows={s.windows} />
            <p className="mt-1.5 text-xs text-muted-foreground">{t('ussd.script.windowsHint')}</p>
          </div>
        </div>
        <div>
          <h4 className="mb-2 text-sm font-semibold">{t('ussd.script.firstMessage')}</h4>
          <UssdPhoneMock content={s.content} className="sm:w-[240px]" />
        </div>
      </section>

      <section>
        <h4 className="mb-2 text-sm font-semibold">
          {t('ussd.script.states')} <span className="font-normal text-muted-foreground tabular">({s.states.length})</span>
        </h4>
        {s.states.length === 0 ? (
          <p className="text-sm text-muted-foreground">{t('ussd.script.noStates')}</p>
        ) : (
          <div className="overflow-x-auto rounded-xl border scrollbar-thin">
            <table className="w-full min-w-[560px] text-sm">
              <thead>
                <tr className="border-b bg-muted/50 text-left text-xs text-muted-foreground">
                  <th className="px-3 py-2 font-medium">ID</th>
                  <th className="px-3 py-2 font-medium">{t('ussd.script.stepName')}</th>
                  <th className="px-3 py-2 font-medium">{t('ussd.script.stepType')}</th>
                  <th className="px-3 py-2 font-medium">{t('ussd.script.stepContent')}</th>
                  <th className="px-3 py-2 font-medium">{t('ussd.script.defaultNext')}</th>
                </tr>
              </thead>
              <tbody className="divide-y">
                {s.states.map((st) => (
                  <tr key={st.stateId} className="align-top">
                    <td className="px-3 py-2 font-mono tabular">{st.stateId}</td>
                    <td className="px-3 py-2">{st.name}</td>
                    <td className="px-3 py-2 whitespace-nowrap">
                      <Badge variant={st.type === 3 ? 'info' : st.type === 1 ? 'neutral' : 'outline'}>{t(`ussd.stateType.${st.type}`)}</Badge>
                      {st.type === 3 && st.webserviceId != null && <div className="mt-1 font-mono text-xs text-muted-foreground">WS #{st.webserviceId}</div>}
                    </td>
                    <td className="max-w-[260px] px-3 py-2">
                      <span className="whitespace-pre-wrap break-words font-mono text-xs">{st.content || '—'}</span>
                    </td>
                    <td className="px-3 py-2 text-xs">{stepName(st.defaultNextStep)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section>
        <h4 className="mb-2 text-sm font-semibold">
          {t('ussd.script.transitions')} <span className="font-normal text-muted-foreground tabular">({s.transitions.length})</span>
        </h4>
        {s.transitions.length === 0 ? (
          <p className="text-sm text-muted-foreground">{t('ussd.script.noTransitions')}</p>
        ) : (
          <div className="overflow-x-auto rounded-xl border scrollbar-thin">
            <table className="w-full min-w-[480px] text-sm">
              <thead>
                <tr className="border-b bg-muted/50 text-left text-xs text-muted-foreground">
                  <th className="px-3 py-2 font-medium">{t('ussd.script.fromStep')}</th>
                  <th className="px-3 py-2 font-medium">{t('ussd.script.input')}</th>
                  <th className="px-3 py-2 font-medium">{t('ussd.script.toStep')}</th>
                </tr>
              </thead>
              <tbody className="divide-y">
                {s.transitions.map((tr, i) => (
                  <tr key={i}>
                    <td className="px-3 py-2">{stepName(tr.fromStateId)}</td>
                    <td className="px-3 py-2">
                      <Badge variant="outline" className="font-mono">
                        {tr.input === '*' ? t('ussd.script.anyInput') : tr.input}
                      </Badge>
                    </td>
                    <td className="px-3 py-2">{stepName(tr.toStateId)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <p className="mt-1.5 text-xs text-muted-foreground">{t('ussd.script.transitionsHint')}</p>
      </section>
    </div>
  )
}

/**
 * Sửa / nhân bản / bật / tắt một kịch bản. Sửa kịch bản đang bật: USSD đòi tắt trước — hỏi xác nhận, tắt rồi mới mở
 * trình soạn. Tắt bỏ mọi thuê bao đang chờ gửi và không khôi phục được (skippedCount).
 */
function ScriptActions({ s, compact }: { s: UssdScript; compact?: boolean }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const setStatus = useSetUssdScriptStatus()
  const [ask, setAsk] = React.useState<null | 'edit' | 'toggle'>(null)
  // key mới mỗi lần mở: hộp gửi thử luôn bắt đầu trống (không reset state trong effect)
  const [testKey, setTestKey] = React.useState(0)
  const [testOpen, setTestOpen] = React.useState(false)
  const enabled = s.status === 1
  const editPath = `/admin/ussd-scripts/${s.programId}/edit`
  const run = (status: 0 | 1, then?: () => void) => {
    const action = status === 1 ? t('notify.action.ussdScriptEnable') : t('notify.action.ussdScriptDisable')
    setStatus.mutate(
      { id: s.programId, status },
      {
        onSuccess: (r) => {
          notifyOk(action, status === 0 ? `${s.name} — ${t('ussd.scripts.skipped', { count: r.skippedCount })}` : s.name)
          setAsk(null)
          then?.()
        },
        onError: (e) => notifyFail(action, e),
      },
    )
  }
  const btn = (label: string, icon: React.ReactNode, onClick: () => void, variant: 'ghost' | 'outline' = compact ? 'ghost' : 'outline', disabledHint?: string) => (
    <Button
      type="button"
      variant={variant}
      size={compact ? 'icon-sm' : 'sm'}
      aria-label={label}
      title={disabledHint ?? label}
      disabled={disabledHint != null}
      onClick={(e) => {
        e.stopPropagation()
        onClick()
      }}
    >
      {icon}
      {!compact && label}
    </Button>
  )
  return (
    <div className="flex items-center gap-1" onClick={(e) => e.stopPropagation()}>
      {btn(t('common.edit'), <Pencil />, () => (enabled ? setAsk('edit') : navigate(editPath)))}
      {btn(t('ussd.scripts.clone'), <Copy />, () => navigate(`/admin/ussd-scripts/new?from=${s.programId}`))}
      {btn(
        t('ussd.test.button'),
        <Send />,
        () => {
          setTestKey((k) => k + 1)
          setTestOpen(true)
        },
        undefined,
        enabled ? undefined : t('ussd.test.needEnabled'),
      )}
      {btn(enabled ? t('ussd.scripts.disable') : t('ussd.scripts.enable'), <Power className={enabled ? 'text-danger' : 'text-success'} />, () => setAsk('toggle'))}
      <ConfirmDialog
        open={ask != null}
        onOpenChange={(o) => !o && setAsk(null)}
        destructive={enabled}
        title={
          ask === 'edit'
            ? t('ussd.scripts.editEnabledTitle', { name: s.name })
            : enabled
              ? t('ussd.scripts.disableTitle', { name: s.name })
              : t('ussd.scripts.enableTitle', { name: s.name })
        }
        description={ask === 'edit' ? t('ussd.scripts.editEnabledDesc') : enabled ? t('ussd.scripts.disableDesc') : t('ussd.scripts.enableDesc')}
        confirmLabel={ask === 'edit' ? t('ussd.scripts.disableAndEdit') : enabled ? t('ussd.scripts.disable') : t('ussd.scripts.enable')}
        loading={setStatus.isPending}
        onConfirm={() => (ask === 'edit' ? run(0, () => navigate(editPath)) : run(enabled ? 0 : 1))}
      />
      <TestDialog key={testKey} s={s} open={testOpen} onOpenChange={setTestOpen} />
    </div>
  )
}

/**
 * Gửi thử kịch bản tới đúng một số. Định dạng kiểm ngay khi nhập (20 + 8 chữ số hoặc 30 + 7 chữ số, có thể kèm 856 /
 * +856 / 0); sai thì không gọi BE — BE kiểm lại lần nữa trước khi gọi USSD.
 */
function TestDialog({ s, open, onOpenChange }: { s: UssdScript; open: boolean; onOpenChange: (o: boolean) => void }) {
  const { t } = useTranslation()
  const test = useTestUssdScript()
  // khoá theo số trong lần mở hộp thoại này: gửi lại cùng số (tự động khi lỗi mạng, hoặc bấm lại) → USSD trả DUPLICATE,
  // không push trùng; đổi sang số khác → khoá mới
  const [sent, setSent] = React.useState<{ isdn: string; key: string } | null>(null)
  const [isdn, setIsdn] = React.useState('')
  const [touched, setTouched] = React.useState(false)
  const [serverError, setServerError] = React.useState<string | null>(null)
  const value = isdn.trim()
  const valid = USSD_TEST_ISDN.test(value)
  const error = serverError ?? (touched && !valid ? (value === '' ? t('ussd.test.required') : t('ussd.test.invalid')) : null)
  const action = t('notify.action.ussdScriptTest')

  const submit = () => {
    setTouched(true)
    if (!valid || test.isPending) return
    setServerError(null)
    const key = sent?.isdn === value ? sent.key : newRequestKey()
    if (sent?.isdn !== value) setSent({ isdn: value, key })
    test.mutate(
      { id: s.programId, isdn: value, requestKey: key },
      {
        onSuccess: (r) => {
          notifyOk(
            action,
            `${s.name} → ${r.isdn}: ${t(`ussd.test.result.${r.result === 'DUPLICATE' ? 'DUPLICATE' : 'INSERTED'}`)}` +
              (r.viaCopy ? ` (${t('ussd.test.viaCopy', { id: r.viaProgramId })})` : ''),
          )
          onOpenChange(false)
        },
        onError: (e) => {
          const fieldErr = e instanceof ApiError ? e.errors.find((x) => x.field === 'isdn') : undefined
          if (fieldErr) setServerError(fieldErr.message)
          else notifyFail(action, e)
        },
      },
    )
  }

  return (
    <FormDialog
      open={open}
      onOpenChange={onOpenChange}
      title={t('ussd.test.title', { name: s.name })}
      description={t('ussd.test.desc')}
      submitLabel={t('ussd.test.submit')}
      loading={test.isPending}
      onSubmit={submit}
    >
      <Field label={t('ussd.test.isdn')} htmlFor="ussd-test-isdn" required error={error} hint={error ? undefined : t('ussd.test.hint')}>
        <Input
          id="ussd-test-isdn"
          inputMode="tel"
          autoComplete="off"
          autoFocus
          maxLength={20}
          placeholder="2055551234"
          value={isdn}
          aria-invalid={error != null}
          onChange={(e) => {
            setIsdn(e.target.value)
            setServerError(null)
          }}
          onBlur={() => setTouched(true)}
        />
      </Field>
      <p className="flex gap-2 rounded-lg border border-warning/30 bg-warning-soft px-3 py-2 text-xs text-foreground/85">
        <AlertTriangle className="mt-0.5 size-3.5 shrink-0 text-warning" />
        {t('ussd.test.warn')}
      </p>
    </FormDialog>
  )
}

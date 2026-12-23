import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Pencil, Plus, Target } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import type { GoalCategory } from '@/api/types'
import { useGoalCategories, useSaveGoalCategory } from '@/features/campaign/api'
import { DataTable, type Column } from '@/components/common/DataTable'
import { Field, FormDialog } from '@/components/common/dialogs'
import { Button } from '@/components/ui/button'
import { Input, Textarea } from '@/components/ui/input'
import { Switch } from '@/components/ui/misc'
import { fmtDateTime } from '@/lib/format'
import { notifyFail, notifyOk } from '@/lib/notify'

/** Khớp GoalCategoryService.CODE ở BE: chữ in hoa / số / _, bắt đầu bằng chữ, tối đa 32 ký tự. */
const CODE_RE = /^[A-Z][A-Z0-9_]{0,31}$/

/**
 * Danh mục "Mục tiêu chuẩn" (SRS UC-21 tab Chính sách gửi chung, UC-06 trường 15). Chung cho cả hệ thống, chỉ SUPER_ADMIN
 * vào được trang này: thêm / sửa / bật-tắt, không xoá. Tắt chỉ ẩn khỏi wizard; chiến dịch đã gắn vẫn giữ.
 */
export function GoalCategoryCard() {
  const { t } = useTranslation()
  const list = useGoalCategories()
  const save = useSaveGoalCategory()

  // Dialog: target giữ lại khi đóng để nội dung không biến mất giữa animation; seq đổi mỗi lần mở để form khởi tạo lại
  const [formOpen, setFormOpen] = React.useState(false)
  const [target, setTarget] = React.useState<GoalCategory | null>(null)
  const [seq, setSeq] = React.useState(0)
  const openForm = (g: GoalCategory | null) => {
    setTarget(g)
    setSeq((n) => n + 1)
    setFormOpen(true)
  }

  const toggle = (g: GoalCategory, enabled: boolean) => {
    const action = enabled ? t('notify.action.goalCategoryEnable') : t('notify.action.goalCategoryDisable')
    save.mutate(
      { id: g.id, body: { name: g.name, description: g.description, enabled } },
      { onSuccess: (r) => notifyOk(action, r.name), onError: (err) => notifyFail(action, err) },
    )
  }

  const stop = (e: React.SyntheticEvent) => e.stopPropagation()
  const columns: Column<GoalCategory>[] = [
    { key: 'code', header: t('goalCategory.col.code'), width: '160px', cell: (g) => <div className="truncate font-mono text-xs font-semibold" title={g.code}>{g.code}</div> },
    {
      key: 'name',
      header: t('goalCategory.col.name'),
      cell: (g) => (
        <div className="min-w-0">
          <div className="truncate text-sm font-medium" title={g.name}>{g.name}</div>
          {g.description && <div className="truncate text-xs text-muted-foreground" title={g.description}>{g.description}</div>}
        </div>
      ),
    },
    {
      key: 'updated',
      header: t('goalCategory.col.updated'),
      width: '168px',
      cell: (g) => (
        <div className="min-w-0 text-sm whitespace-nowrap">
          <div className="truncate tabular">{fmtDateTime(g.updatedAt ?? g.createdAt)}</div>
          <div className="truncate text-xs text-muted-foreground" title={g.updatedBy ?? g.createdBy ?? undefined}>{g.updatedBy ?? g.createdBy ?? '—'}</div>
        </div>
      ),
    },
    {
      key: 'enabled',
      header: t('goalCategory.col.enabled'),
      align: 'center',
      width: '104px',
      cell: (g) => (
        <span onClick={stop} onKeyDown={stop} className="inline-flex">
          <Switch
            checked={g.enabled}
            disabled={save.isPending && save.variables?.id === g.id}
            onCheckedChange={(v) => toggle(g, v)}
            aria-label={`${t('goalCategory.col.enabled')} ${g.name}`}
          />
        </span>
      ),
    },
    {
      key: 'actions',
      header: <span className="sr-only">{t('common.actions')}</span>,
      align: 'right',
      width: '64px',
      cell: (g) => (
        <div className="flex justify-end" onClick={stop} onKeyDown={stop}>
          <Button size="icon-sm" variant="ghost" onClick={() => openForm(g)} aria-label={`${t('common.edit')} ${g.name}`} title={t('common.edit')}>
            <Pencil />
          </Button>
        </div>
      ),
    },
  ]

  return (
    <section className="max-w-3xl" aria-labelledby="goal-category-title" data-testid="goal-categories">
      <DataTable
        fixed
        minWidth="680px"
        toolbar={
          <>
            <div className="flex min-w-0 flex-1 items-start gap-3">
              <span className="grid size-8 shrink-0 place-items-center rounded-lg bg-brand-50 text-brand-600 dark:bg-brand-500/15">
                <Target className="size-4" />
              </span>
              <div className="min-w-0">
                <h3 id="goal-category-title" className="font-semibold">
                  {t('goalCategory.title')}
                </h3>
                <p className="text-sm text-muted-foreground">{t('goalCategory.desc')}</p>
              </div>
            </div>
            <Button onClick={() => openForm(null)}>
              <Plus />
              {t('goalCategory.add')}
            </Button>
          </>
        }
        columns={columns}
        rows={list.data}
        rowKey={(g) => g.id}
        loading={list.isLoading}
        error={list.isError ? errorMessage(list.error) : undefined}
        empty={t('goalCategory.empty')}
        onRowClick={openForm}
      />

      <GoalCategoryDialog key={seq} open={formOpen} onOpenChange={setFormOpen} target={target} />
    </section>
  )
}

/** Thêm / sửa một mục tiêu. Mã chỉ nhập khi thêm mới. Khởi tạo lại mỗi lần mở nhờ `key`. */
function GoalCategoryDialog({ open, onOpenChange, target }: { open: boolean; onOpenChange: (o: boolean) => void; target: GoalCategory | null }) {
  const { t } = useTranslation()
  const save = useSaveGoalCategory()
  const all = useGoalCategories()
  const [code, setCode] = React.useState(target?.code ?? '')
  const [name, setName] = React.useState(target?.name ?? '')
  const [description, setDescription] = React.useState(target?.description ?? '')
  const [enabled, setEnabled] = React.useState(target?.enabled ?? true)
  const [codeErr, setCodeErr] = React.useState<string | null>(null)
  const [nameErr, setNameErr] = React.useState<string | null>(null)
  const action = target ? t('notify.action.goalCategoryUpdate') : t('notify.action.goalCategoryCreate')

  const onSubmit = () => {
    const c = code.trim().toUpperCase()
    const cErr = !target && !CODE_RE.test(c) ? t('goalCategory.codeInvalid') : null
    const nErr = name.trim() ? null : t('goalCategory.nameRequired')
    setCodeErr(cErr)
    setNameErr(nErr)
    if (cErr || nErr) return
    save.mutate(
      { id: target?.id, body: { code: target ? undefined : c, name: name.trim(), description: description.trim() || null, enabled } },
      {
        onSuccess: (r) => {
          notifyOk(action, r.name)
          onOpenChange(false)
        },
        onError: (e) => {
          // Trùng mã / tên, sai dạng: hiện ngay dưới ô nhập, toast vẫn báo kèm nguyên nhân
          if (e instanceof ApiError) {
            const byField = (f: string) => e.errors.find((x) => x.field === f)?.message
            if (e.statusCode === 'GOAL_CATEGORY_DUPLICATE') {
              // 409 không kèm trường: mã đã có trong danh sách ⇒ trùng mã, ngược lại trùng tên
              if (!target && all.data?.some((g) => g.code === c)) setCodeErr(e.message)
              else setNameErr(e.message)
            }
            if (byField('code')) setCodeErr(byField('code') ?? null)
            if (byField('name')) setNameErr(byField('name') ?? null)
          }
          notifyFail(action, e)
        },
      },
    )
  }

  return (
    <FormDialog
      open={open}
      onOpenChange={onOpenChange}
      title={target ? t('goalCategory.editTitle', { name: target.name }) : t('goalCategory.addTitle')}
      submitLabel={target ? t('common.saveChanges') : t('goalCategory.add')}
      loading={save.isPending}
      onSubmit={onSubmit}
    >
      <Field label={t('goalCategory.code')} htmlFor="gc-code" required={!target} error={codeErr} hint={codeErr ? undefined : t('goalCategory.codeHint')}>
        <Input
          id="gc-code"
          value={code}
          onChange={(e) => {
            setCode(e.target.value.toUpperCase())
            setCodeErr(null)
          }}
          placeholder="CHURN_PREVENTION"
          className="font-mono"
          maxLength={32}
          disabled={!!target}
          aria-invalid={!!codeErr}
          autoFocus={!target}
        />
      </Field>
      <Field label={t('goalCategory.name')} htmlFor="gc-name" required error={nameErr}>
        <Input
          id="gc-name"
          value={name}
          onChange={(e) => {
            setName(e.target.value)
            setNameErr(null)
          }}
          placeholder={t('goalCategory.namePh')}
          maxLength={100}
          aria-invalid={!!nameErr}
          autoFocus={!!target}
        />
      </Field>
      <Field label={t('goalCategory.description')} htmlFor="gc-desc">
        <Textarea id="gc-desc" rows={2} value={description} onChange={(e) => setDescription(e.target.value)} maxLength={500} />
      </Field>
      <label className="flex items-center gap-3 text-sm">
        <Switch checked={enabled} onCheckedChange={setEnabled} />
        {t('goalCategory.enabled')}
      </label>
    </FormDialog>
  )
}

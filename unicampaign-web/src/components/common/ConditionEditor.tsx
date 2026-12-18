import * as React from 'react'
import { useTranslation } from 'react-i18next'
import type { TFunction } from 'i18next'
import { toast } from 'sonner'
import { Copy, Plus, Trash2 } from 'lucide-react'
import { ApiError, errorMessage } from '@/api/client'
import type { SegmentAttribute, SegmentCondition } from '@/api/types'
import { useJourneyAttributes, useJourneySqlPreview, useSegmentSqlPreview } from '@/features/campaign/api'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { Skeleton } from '@/components/ui/misc'
import { cn } from '@/lib/utils'
import { isComplete, MAX_CONDITIONS } from '@/lib/conditions'

type Op = SegmentCondition['operator']


/** Phép so sánh dùng được theo kiểu thuộc tính — khớp ALLOWED của SegmentSqlBuilder (BE). */
const OPS_BY_TYPE: Record<SegmentAttribute['dataType'], Op[]> = {
  STRING: ['EQ', 'NEQ', 'IN', 'IS_NULL'],
  NUMBER: ['EQ', 'NEQ', 'GT', 'GTE', 'LT', 'LTE', 'BETWEEN', 'IN', 'IS_NULL'],
  BOOLEAN: ['EQ', 'NEQ', 'IS_NULL'],
  DATE: ['EQ', 'NEQ', 'GT', 'GTE', 'LT', 'LTE', 'BETWEEN', 'IS_NULL'],
  EVENT: ['EQ', 'NEQ', 'IN'],
}
const ALL_OPS = OPS_BY_TYPE.NUMBER

/** Ô nhập theo kiểu thuộc tính: DATE dùng ô chọn ngày (giá trị yyyy-MM-dd), NUMBER ô số, còn lại ô chữ. */
function inputType(a: SegmentAttribute | undefined) {
  return a?.dataType === 'DATE' ? 'date' : a?.dataType === 'NUMBER' ? 'number' : 'text'
}

/**
 * Danh sách chọn: true/false cho BOOLEAN, giá trị phổ biến của ngày dữ liệu mới nhất cho thuộc tính có danh sách. Giá trị
 * đã lưu nhưng không còn trong danh sách (dữ liệu ngày mới khác) vẫn giữ để không mất điều kiện cũ.
 */
function valueOptions(a: SegmentAttribute, current: string) {
  const list = a.dataType === 'BOOLEAN' ? ['true', 'false'] : (a.options ?? [])
  return (current && !list.includes(current) ? [current, ...list] : list).map((o) => ({ value: o, label: o }))
}

/** Thuộc tính sự kiện đọc thành "đã đăng ký / chưa đăng ký / đã đăng ký một trong", còn lại theo phép so sánh. */
function opLabel(t: TFunction, op: Op, a: SegmentAttribute | undefined) {
  return a?.dataType === 'EVENT' && OPS_BY_TYPE.EVENT.includes(op) ? t(`opEvent.${op}`) : t(`op.${op}`)
}

/**
 * Các dòng điều kiện lọc (thuộc tính · phép so sánh · giá trị, nối AND/OR theo thứ tự — AND ưu tiên hơn OR như BE).
 * Dùng cho tệp QUERY (`useSegmentAttributes`) và điều kiện hành trình chiến dịch (`useJourneyAttributes`).
 */
export function ConditionRows({
  conditions,
  onChange,
  attributes,
  minRows = 1,
  addDefault,
  toolbar,
}: {
  conditions: SegmentCondition[]
  onChange: (c: SegmentCondition[]) => void
  attributes: SegmentAttribute[] | undefined
  /** Số dòng tối thiểu: tệp QUERY 1, điều kiện hành trình 0 (xoá hết = không lọc). */
  minRows?: number
  addDefault: SegmentCondition
  /** Nút phụ bên phải hàng "Thêm điều kiện" (ước tính, xem SQL…). */
  toolbar?: React.ReactNode
}) {
  const { t } = useTranslation()
  const attrOf = (f: string) => attributes?.find((a) => a.field === f)
  const upd = (i: number, p: Partial<SegmentCondition>) => onChange(conditions.map((x, j) => (j === i ? { ...x, ...p } : x)))
  const pickField = (i: number, field: string) => {
    const next = attrOf(field)
    const allowed = next ? OPS_BY_TYPE[next.dataType] : ALL_OPS
    const op = conditions[i].operator
    upd(i, { field, value: '', valueTo: undefined, operator: allowed.includes(op) ? op : allowed[0] })
  }

  return (
    <>
      <div className="grid gap-2">
        {conditions.map((c, i) => {
          const a = attrOf(c.field)
          const allowed = a ? OPS_BY_TYPE[a.dataType] : ALL_OPS
          // phép so sánh đã lưu mà không hợp lệ với thuộc tính (dữ liệu tạo qua API) vẫn hiện để người dùng thấy và đổi
          const ops = allowed.includes(c.operator) ? allowed : [...allowed, c.operator]
          return (
            // Màn hẹp: dòng 1 = nối · thuộc tính · xoá, dòng 2 = phép so sánh · giá trị; từ sm trở lên một hàng 5 cột
            <div
              key={i}
              className="grid grid-cols-[80px_minmax(0,1fr)_36px] items-center gap-2 border-b border-dashed pb-2 last:border-0 last:pb-0 sm:grid-cols-[84px_minmax(0,1.4fr)_minmax(110px,1fr)_minmax(0,1.2fr)_36px] sm:border-0 sm:pb-0"
            >
              {i === 0 ? (
                <span className="text-center text-xs font-medium text-muted-foreground">{t('segment.where')}</span>
              ) : (
                <Select size="sm" value={c.join} onValueChange={(v) => upd(i, { join: v as 'AND' | 'OR' })} options={[{ value: 'AND', label: 'AND' }, { value: 'OR', label: 'OR' }]} />
              )}
              <Select
                size="sm"
                value={c.field}
                onValueChange={(v) => pickField(i, v)}
                options={(attributes ?? []).map((x) => ({ value: x.field, label: t(`attr.${x.field}`, { defaultValue: x.field }), group: t(`attrGroup.${x.group}`) }))}
              />
              <div className="col-span-full grid grid-cols-2 gap-2 sm:contents">
                <Select size="sm" value={c.operator} onValueChange={(v) => upd(i, { operator: v as Op })} options={ops.map((o) => ({ value: o, label: opLabel(t, o, a) }))} />
                {c.operator === 'IS_NULL' ? (
                  <span />
                ) : a?.options?.length || a?.dataType === 'BOOLEAN' ? (
                  <Select size="sm" value={c.value} onValueChange={(v) => upd(i, { value: v })} placeholder={t('common.choose')} options={valueOptions(a, c.value)} />
                ) : c.operator === 'BETWEEN' ? (
                  <div className="flex gap-1.5">
                    <Input className="h-8 min-w-0" type={a?.dataType === 'DATE' ? 'date' : 'number'} step="any" value={c.value} onChange={(e) => upd(i, { value: e.target.value })} aria-label={t('condition.from')} />
                    <Input className="h-8 min-w-0" type={a?.dataType === 'DATE' ? 'date' : 'number'} step="any" value={c.valueTo ?? ''} onChange={(e) => upd(i, { valueTo: e.target.value })} aria-label={t('condition.to')} />
                  </div>
                ) : (
                  <Input
                    className={cn('h-8', (a?.dataType === 'EVENT' || a?.field === 'isdn') && 'font-mono')}
                    type={inputType(a)}
                    step="any"
                    value={c.value}
                    // Số thuê bao: BE chuẩn hoá 020… / 20… / +856… về 856… (IsdnNormalizer)
                    placeholder={a?.dataType === 'EVENT' ? t('condition.packagePh') : a?.field !== 'isdn' ? undefined : c.operator === 'IN' ? t('condition.isdnListPh') : t('condition.isdnPh')}
                    onChange={(e) => upd(i, { value: e.target.value })}
                  />
                )}
              </div>
              <Button variant="ghost" size="icon-sm" className="col-start-3 row-start-1 sm:col-start-auto sm:row-start-auto" disabled={conditions.length <= minRows} onClick={() => onChange(conditions.filter((_, j) => j !== i))} aria-label={t('common.delete')}>
                <Trash2 />
              </Button>
            </div>
          )
        })}
      </div>
      <div className="mt-3 flex flex-wrap items-center gap-2">
        <Button variant="ghost" size="sm" disabled={conditions.length >= MAX_CONDITIONS} onClick={() => onChange([...conditions, addDefault])}>
          <Plus />
          {t('segment.addCondition')}
        </Button>
        {toolbar && <div className="ml-auto flex items-center gap-3">{toolbar}</div>}
      </div>
    </>
  )
}

/**
 * Điều kiện dạng chữ một dòng để xem (trang chi tiết chiến dịch): "NẾU Lưu lượng data bằng 0 OR …". Thuộc tính hành
 * trình là tập cha của thuộc tính tệp QUERY nên dùng được cho cả hai.
 */
export function ConditionSummary({ conditions, className }: { conditions: SegmentCondition[]; className?: string }) {
  const { t } = useTranslation()
  const { data: attributes } = useJourneyAttributes()
  return (
    <p className={cn('text-[13px] text-muted-foreground', className)}>
      <span className="font-medium">{t('segment.where')}</span>{' '}
      {conditions.map((c, i) => {
        const a = attributes?.find((x) => x.field === c.field)
        const value = c.operator === 'IS_NULL' ? '' : c.operator === 'BETWEEN' ? `${c.value} – ${c.valueTo ?? ''}` : c.value
        return (
          <React.Fragment key={i}>
            {i > 0 && <span className="font-medium"> {c.join} </span>}
            <span className="text-foreground/85">
              {t(`attr.${c.field}`, { defaultValue: c.field })} {opLabel(t, c.operator, a)}
              {value && <span className="font-mono"> {value}</span>}
            </span>
          </React.Fragment>
        )
      })}
    </p>
  )
}

/** Lỗi 400 của BE kèm lý do từng điều kiện ("Phép so sánh GT không dùng được cho …") — hiện lý do thay câu chung. */
function previewError(e: unknown) {
  return e instanceof ApiError && e.errors.length ? [...new Set(e.errors.map((x) => x.message))].join(' · ') : errorMessage(e)
}

function useDebounced<T>(value: T, ms: number): T {
  const [v, setV] = React.useState(value)
  React.useEffect(() => {
    const id = setTimeout(() => setV(value), ms)
    return () => clearTimeout(id)
  }, [value, ms])
  return v
}

/**
 * Câu SQL của điều kiện lọc, cập nhật theo điều kiện (trễ 400ms). BE sinh từ đúng bộ dựng WHERE sẽ chạy, nên khớp
 * thứ tự ưu tiên AND/OR thật; chỉ khác là giá trị điền sẵn thay cho tham số. `journey`: điều kiện hành trình chiến
 * dịch — thuộc tính sự kiện thành EXISTS, mốc bắt đầu hành trình hiện là :journey_start.
 */
export function SqlPreview({ conditions, scope, id }: { conditions: SegmentCondition[]; scope: 'segment' | 'journey'; id?: string }) {
  const { t } = useTranslation()
  const debounced = useDebounced(conditions, 400)
  const complete = debounced.length > 0 && debounced.every(isComplete)
  const segmentQ = useSegmentSqlPreview(debounced, complete && scope === 'segment')
  const journeyQ = useJourneySqlPreview(debounced, complete && scope === 'journey')
  const q = scope === 'segment' ? segmentQ : journeyQ
  const boxRef = React.useRef<HTMLDivElement>(null)
  const sql = complete && !q.isError ? q.data?.sql : undefined

  const copy = async () => {
    if (!sql) return
    try {
      // clipboard API chỉ có ở HTTPS/localhost — server nội bộ chạy http nên cần cách cũ.
      // Textarea tạm đặt trong khung này: đặt ngoài thì bẫy focus của Dialog cướp lại focus, mất vùng chọn.
      if (window.isSecureContext && navigator.clipboard) await navigator.clipboard.writeText(sql)
      else {
        const ta = document.createElement('textarea')
        ta.value = sql
        ta.setAttribute('readonly', '')
        ta.className = 'fixed top-0 left-0 opacity-0'
        boxRef.current!.appendChild(ta)
        ta.select()
        const ok = document.execCommand('copy')
        ta.remove()
        if (!ok) throw new Error('copy')
      }
      toast.success(t('segment.sqlCopied'))
    } catch {
      toast.error(t('segment.sqlCopyFailed'))
    }
  }

  return (
    // contain inline-size: dòng SQL dài cuộn trong khung, không nới rộng thẻ cha (trang wizard bị tràn ngang)
    <div id={id} ref={boxRef} className="mt-3 overflow-hidden rounded-xl border [contain:inline-size]">
      <div className="flex flex-wrap items-center gap-x-2 gap-y-1 border-b bg-muted/40 px-3 py-1.5">
        <span className="text-xs font-medium">{t('segment.sqlTitle')}</span>
        <span className="text-xs text-muted-foreground">{scope === 'journey' ? t('condition.sqlNote') : t('segment.sqlNote')}</span>
        <Button variant="ghost" size="sm" className="ml-auto" disabled={!sql} onClick={copy}>
          <Copy />
          {t('segment.copySql')}
        </Button>
      </div>
      {!complete ? (
        <p className="px-3 py-3 text-xs text-muted-foreground">{t('segment.sqlIncomplete')}</p>
      ) : q.isError ? (
        <p className="px-3 py-3 text-xs text-danger">{previewError(q.error)}</p>
      ) : sql ? (
        <pre aria-label={t('segment.sqlTitle')} className={cn('max-h-56 overflow-auto px-3 py-2.5 font-mono text-xs leading-relaxed whitespace-pre scrollbar-thin', q.isPlaceholderData && 'opacity-60')}>
          {sql}
        </pre>
      ) : (
        <div className="grid gap-2 px-3 py-3">
          <Skeleton className="h-3 w-1/3" />
          <Skeleton className="h-3 w-1/2" />
          <Skeleton className="h-3 w-2/5" />
        </div>
      )}
    </div>
  )
}

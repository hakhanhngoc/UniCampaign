import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { ArrowLeft, ArrowRight, Check, FlaskConical, GitBranch, Rocket, Lock, Send } from 'lucide-react'
import { ApiError } from '@/api/client'
import type { CampaignDetail, CampaignInput, CampaignRef, CampaignSchedule, CostEstimateInput } from '@/api/types'
import { canSpawnInherited, describeRelative, relativeForSave, validateRelative } from '@/features/campaign/chain'
import { InheritTag } from '@/features/campaign/chainUi'
import { useDebounced } from '@/features/sync/api'
import { ConfirmDialog, NoticeDialog } from '@/components/common/dialogs'
import { describeFrame, loadSchedule, newFrame, scheduleForSave, validateSchedule, type ScheduleError } from '@/features/campaign/schedule'
import {
  useAvailableGoalCategories,
  useAvailableSenderCodes,
  useCampaign,
  useChainPreview,
  useChainSources,
  useNotificationSettings,
  useSaveCampaign,
  useSegment,
} from '@/features/campaign/api'
import { goalCategoryLabel } from '@/features/campaign/goalCategory'
import { useCostEstimate } from '@/features/campaign/cost'
import { PageHeader } from '@/components/common/PageHeader'
import { EmptyState } from '@/components/common/EmptyState'
import { useMayOperateCampaign } from '@/features/campaign/ownership'
import { useCan } from '@/features/auth/permissions'
import { Field } from '@/components/common/dialogs'
import { ChannelChips } from '@/components/common/status'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input, Textarea } from '@/components/ui/input'
import { RadioCard, RadioGroup, Skeleton, Switch } from '@/components/ui/misc'
import { Select } from '@/components/ui/select'
import { Badge } from '@/components/ui/badge'
import { fmtDateTime, fmtKip, fmtNumber } from '@/lib/format'
import { cn } from '@/lib/utils'
import { notifyFail, notifyOk } from '@/lib/notify'
import { ActionsStep, newGroup, validateActions } from './ActionsStep'
import { BasicsStep } from './BasicsStep'
import { SegmentPicker } from './SegmentPicker'
import { GoalConditions } from './GoalConditions'
import { ScheduleStep } from './ScheduleStep'
import { TestSendPanel } from './TestSendPanel'
import { AudienceModeCards, InheritAudience, type AudienceMode } from './InheritAudience'
import { RelativeScheduleStep } from './RelativeScheduleStep'
import { CostBreakdown } from './CostBreakdown'
import { ExcludeCampaignsField } from './ExcludeCampaignsField'
import { campaignRefLabel } from '@/features/campaign/exclusion'
import { isComplete } from '@/lib/conditions'
import { ACTION_CHANNEL, groupsForMode, withDefaultSender } from './actionMeta'

const STEPS = ['basics', 'audience', 'actions', 'schedule', 'goal', 'review'] as const
type Step = (typeof STEPS)[number]

/** Trần KH chạy thử khi chưa tải được cấu hình hệ thống (testModeMaxCustomers, V27 — mặc định BE cũng là 1000) */
const FALLBACK_TEST_MAX = 1000
/** Dự phòng khi không tải được cấu hình gửi tin hệ thống (QA DEV-015 tiêu chí 5) */
const FALLBACK_SILENT = { enabled: true, from: '21:00', to: '07:00' }

/** Lịch tương đối mặc định của chiến dịch kế thừa: 1 ngày sau lần chạy của nguồn, 09:00 */
const RELATIVE_DEFAULT: CampaignSchedule = { type: 'AFTER_INTERVAL', startAt: null, endAt: null, relative: { offsetDays: 1, fixedDay: null, runTime: '09:00' } }

function defaultSchedule(): CampaignSchedule {
  const start = new Date(Date.now() + 86400_000)
  start.setHours(9, 0, 0, 0)
  const end = new Date(start.getTime() + 14 * 86400_000)
  return { type: 'ONCE', startAt: start.toISOString(), endAt: end.toISOString(), advanced: false, frames: [newFrame()] }
}

function emptyDraft(
  mode: 'OFFICIAL' | 'TEST',
  t: (k: string) => string,
  from: { groupId: number | null; inherit: boolean; parentId: number | null },
): CampaignInput {
  const schedule = from.inherit ? RELATIVE_DEFAULT : defaultSchedule()
  return {
    name: '',
    mode,
    type: 'STATIC',
    groupId: from.groupId,
    segmentId: null,
    excludeCampaignIds: [],
    targetCount: 0,
    channels: [],
    startAt: schedule.startAt,
    endAt: schedule.endAt,
    description: '',
    language: 'LO',
    testIsdns: [],
    actionGroups: [newGroup(`${t('campaign.wizard.group')} A`, 100)],
    // silentHours để trống: mặc định theo cấu hình hệ thống GET /settings/notification (QA DEV-015), xem `silent`
    schedule,
    goal: { mode: 'AUTO_OCS', description: '', attributionWindowDays: 7, stopOnGoal: true, maxNoResponse: 3, conditions: [], categoryId: null },
    budget: { expected: 0, max: null },
    // R1 (SRS 3.2.1.4.1): người dùng tự nhập giới hạn chạy thử — không điền sẵn
    testLimit: null,
    eventTemplate: null,
    // Chiến dịch kế thừa (tạo từ Chi tiết nhóm / "Lưu và tạo kế thừa tiếp"): nguồn đặt sẵn khi có ?parent=
    parentCampaignId: from.inherit ? from.parentId : null,
    inheritType: null,
  }
}

function fromDetail(c: CampaignDetail): CampaignInput {
  const { id: _i, code: _c, status: _s, createdAt: _ca, createdBy: _cb, sentRate: _sr, openRate: _or, conversionRate: _cr, uplift: _u, rejectReason: _rr, history: _h, groupName: _gn, segmentName: _sn, expectedCost: _ec, excludeCampaigns: _ex, goalCategory: _gc, chain: _ch, parentCampaign: _pc, rootCampaign: _rc, deletable: _d, ...rest } = c
  void [_i, _c, _s, _ca, _cb, _sr, _or, _cr, _u, _rr, _h, _gn, _sn, _ec, _ex, _gc, _ch, _pc, _rc, _d]
  return { ...rest, schedule: loadSchedule(rest.schedule) }
}

/** {@code incomplete}: bước còn thiếu / sai — không đánh dấu ✓ dù đã đi qua (nháp mở lại có thể chưa đủ thông tin). */
function Stepper({ step, done, incomplete, onGo }: { step: Step; done: Set<Step>; incomplete: Set<Step>; onGo: (s: Step) => void }) {
  const { t } = useTranslation()
  const cur = STEPS.indexOf(step)
  return (
    <ol className="flex gap-1 overflow-x-auto pb-1 lg:flex-col lg:gap-0.5 lg:overflow-visible">
      {STEPS.map((s, i) => {
        const active = s === step
        const isDone = done.has(s) && !active && !incomplete.has(s)
        const reachable = i <= cur || done.has(STEPS[i - 1])
        return (
          <li key={s} className="shrink-0">
            <button
              disabled={!reachable}
              onClick={() => onGo(s)}
              className={cn(
                'flex w-full cursor-pointer items-center gap-3 rounded-xl px-3 py-2.5 text-left text-sm transition disabled:cursor-not-allowed disabled:opacity-50',
                active ? 'bg-card font-semibold shadow-card ring-1 ring-border' : 'hover:bg-muted/70',
              )}
            >
              <span
                className={cn(
                  'grid size-7 shrink-0 place-items-center rounded-full text-xs font-semibold tabular',
                  active ? 'bg-primary text-primary-foreground' : isDone ? 'bg-success-soft text-success' : 'bg-muted text-muted-foreground',
                )}
              >
                {isDone ? <Check className="size-3.5" strokeWidth={3} /> : i + 1}
              </span>
              <span className="whitespace-nowrap">{t(`campaign.wizard.steps.${s}`)}</span>
            </button>
          </li>
        )
      })}
    </ol>
  )
}

/** Đổi URL trong cùng route (vd. "Lưu và tạo kế thừa tiếp" từ /campaigns/new sang /campaigns/new?parent=…) → dựng lại wizard. */
export default function CampaignWizardPage() {
  const loc = useLocation()
  return <CampaignWizard key={loc.pathname + loc.search} />
}

const posId = (v: string | null) => {
  const n = Number(v)
  return Number.isInteger(n) && n > 0 ? n : null
}

function CampaignWizard() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const { id } = useParams()
  const [sp] = useSearchParams()
  const editId = id ? Number(id) : null
  const existing = useCampaign(editId)
  // Mở từ màn Chi tiết nhóm: tạo mới ?group= (kèm ?inherit=1&parent= khi tạo chiến dịch kế thừa), sửa ?fromGroup=
  const urlGroup = editId ? null : posId(sp.get('group'))
  const fromGroup = editId ? posId(sp.get('fromGroup')) : null
  const urlInherit = urlGroup != null && sp.get('inherit') === '1'
  const [draft, setDraft] = React.useState<CampaignInput>(() =>
    emptyDraft(sp.get('mode') === 'TEST' ? 'TEST' : 'OFFICIAL', t, { groupId: urlGroup, inherit: urlInherit, parentId: posId(sp.get('parent')) }),
  )
  /** Nguồn khách hàng của chiến dịch mới thuộc nhóm; chiến dịch đã lưu giữ nguyên (BE không tách / gắn chuỗi khi sửa). */
  const [audienceMode, setAudienceMode] = React.useState<AudienceMode>(urlInherit ? 'INHERIT' : 'SEGMENT')
  /** Hộp thoại chuỗi: P-01 gửi duyệt cả chuỗi, P-05 rút chuỗi đang chờ duyệt, P-06 chuỗi vừa được duyệt, P-09 ảnh hưởng phía sau */
  const [chainDialog, setChainDialog] = React.useState<
    | { kind: 'p01' | 'p05'; run: () => void }
    | { kind: 'p06' }
    | { kind: 'p09'; message: string; run: () => void }
    | null
  >(null)
  const [step, setStep] = React.useState<Step>('basics')
  const [done, setDone] = React.useState<Set<Step>>(new Set())
  const [error, setError] = React.useState<string | null>(null)
  /** Lỗi 409 CAMPAIGN_NAME_DUPLICATE hiển thị ngay ở trường Tên (QA DEV-004) */
  const [nameError, setNameError] = React.useState<string | null>(null)
  /** Chiến dịch loại trừ kèm tên / mã để hiển thị; draft chỉ giữ id (gửi lên BE). */
  const [excluded, setExcluded] = React.useState<CampaignRef[]>([])
  const loaded = React.useRef(false)
  const mayOperate = useMayOperateCampaign()
  const can = useCan()

  React.useEffect(() => {
    if (existing.data && !loaded.current) {
      loaded.current = true
      setDraft(fromDetail(existing.data))
      setExcluded(existing.data.excludeCampaigns ?? [])
      setDone(new Set(STEPS))
    }
  }, [existing.data])

  // Mục tiêu chuẩn: danh mục đang bật + mục đã lưu (có thể đã bị tắt sau khi gắn — vẫn hiện để không mất lựa chọn)
  const goalCategories = useAvailableGoalCategories()
  const goalOptions = React.useMemo(() => {
    const opts = (goalCategories.data ?? []).map((g) => ({ value: String(g.id), label: g.name }))
    const stored = existing.data?.goalCategory
    if (stored && !opts.some((o) => o.value === String(stored.id))) {
      opts.push({ value: String(stored.id), label: goalCategoryLabel(stored, t) ?? stored.name })
    }
    return opts
  }, [goalCategories.data, existing.data, t])
  const goalCategoryName = goalOptions.find((o) => o.value === String(draft.goal.categoryId ?? ''))?.label

  // Tệp đang chọn đọc riêng theo id: danh sách ở bước 2 có tìm / lọc nên tệp đang chọn có thể không nằm trong đó
  const selectedSegment = useSegment(draft.segmentId)
  const notif = useNotificationSettings()
  // Trần testLimit do quản trị hệ thống cấu hình (tab Chính sách gửi chung), không gán cứng; BE kiểm lại khi lưu
  const testMax = notif.data?.testModeMaxCustomers ?? FALLBACK_TEST_MAX
  const availableSenders = useAvailableSenderCodes()
  const save = useSaveCampaign()
  // Hành động SMS chưa chọn đầu số dùng đầu số SMS đầu tiên workspace được dùng (điền khi kiểm tra / lưu).
  // Chính thức chỉ lưu một nhóm (A/B, đối chứng chỉ có ở Thử nghiệm) — draft vẫn giữ các nhóm khác tới khi lưu.
  const defaultSms = availableSenders.SMS?.[0] ?? null
  const actionGroups = groupsForMode(withDefaultSender(draft.actionGroups, defaultSms), draft.mode)
  const actionChannels = [...new Set(actionGroups.flatMap((g) => g.actions.map((a) => ACTION_CHANNEL[a.type]).filter(Boolean)))] as CampaignInput['channels']

  const set = <K extends keyof CampaignInput>(k: K, v: CampaignInput[K]) => setDraft((d) => ({ ...d, [k]: v }))
  const setSchedule = (p: Partial<CampaignSchedule>) => setDraft((d) => ({ ...d, schedule: { ...d.schedule, ...p } }))
  const segment = selectedSegment.data

  // ── Chuỗi kế thừa ──
  const chain = existing.data?.chain ?? null
  const inherited = editId ? draft.parentCampaignId != null : audienceMode === 'INHERIT' && draft.groupId != null
  /** Đổi Nguồn khách hàng (chỉ chiến dịch mới): kế thừa thì theo danh sách cố định, mục tiêu tự động, lịch tương đối. */
  const switchAudience = (m: AudienceMode) => {
    setAudienceMode(m)
    setDraft((d) =>
      m === 'INHERIT'
        ? { ...d, type: 'STATIC', eventTemplate: null, segmentId: null, goal: { ...d.goal, mode: 'AUTO_OCS' }, schedule: { ...RELATIVE_DEFAULT, silentHours: d.schedule.silentHours } }
        : { ...d, parentCampaignId: null, inheritType: null, schedule: { ...defaultSchedule(), silentHours: d.schedule.silentHours } },
    )
  }
  const sources = useChainSources(draft.groupId, editId, inherited)
  const source = sources.data?.find((s) => s.id === draft.parentCampaignId) ?? null
  const sourceName = source?.name ?? (existing.data?.parentCampaign?.id === draft.parentCampaignId ? existing.data?.parentCampaign?.name : null)
  const rootName = source ? (source.role === 'INHERITED' ? source.rootName : source.name) : (existing.data?.rootCampaign?.name ?? null)
  // Bản xem trước lịch tương đối (bước 4, chặn "Tiếp theo" khi mọi kỳ đều lỗi) — hỏi BE sau khi ngừng gõ
  const relativeKey = useDebounced(inherited ? JSON.stringify(relativeForSave(draft.schedule)) : '', 350)
  const relativeSchedule = React.useMemo(() => (relativeKey ? (JSON.parse(relativeKey) as CampaignSchedule) : null), [relativeKey])
  const chainPreview = useChainPreview(draft.parentCampaignId, relativeSchedule, inherited && relativeSchedule != null)
  const groupLocked = chain
    ? t('group.field.lockedChain')
    : fromGroup
      ? t('group.field.lockedEditFromGroup')
      : urlGroup
        ? t('group.field.lockedFromGroup')
        : null
  const backTo = (cid?: number) => {
    const g = urlGroup ?? fromGroup
    return g ? `/campaigns/groups/${g}${cid ? `?highlight=${cid}` : ''}` : cid ? `/campaigns/${cid}` : editId ? `/campaigns/${editId}` : '/campaigns'
  }

  // QA DEV-015: khung giờ không gửi mặc định = cấu hình hệ thống (không gán cứng). Chiến dịch mới chưa chỉnh → luôn
  // theo hệ thống (derive, không setState trong effect); chiến dịch đã lưu giữ giá trị của nó; đã lưu mà chưa có
  // khung giờ → tắt, bật lên thì lấy giờ hệ thống. Không tải được cấu hình → hằng dự phòng.
  const systemSilent = notif.data ? { enabled: notif.data.silentHoursEnabled, from: notif.data.silentFrom, to: notif.data.silentTo } : FALLBACK_SILENT
  const silent = draft.schedule.silentHours ?? (editId ? { ...systemSilent, enabled: false } : systemSilent)
  const setSilent = (p: Partial<typeof silent>) => setSchedule({ silentHours: { ...silent, ...p } })

  const target = draft.mode === 'TEST' ? Math.min(segment?.totalUsers ?? 0, Number(draft.testLimit) || 0) : (segment?.totalUsers ?? 0)
  // Chi phí dự kiến (SRS BR-06.6) do BE tính theo bảng giá đang khoá — chỉ hỏi ở bước Xem lại; lưu thì BE tính lại
  const costInput: CostEstimateInput = {
    segmentId: inherited ? null : draft.segmentId,
    mode: draft.mode,
    testLimit: draft.mode === 'TEST' ? Number(draft.testLimit) || null : null,
    type: draft.type,
    actionGroups,
    schedule: inherited ? relativeForSave({ ...draft.schedule, silentHours: silent }) : scheduleForSave({ ...draft.schedule, silentHours: silent }),
    startAt: inherited ? null : draft.schedule.startAt,
    endAt: inherited ? null : draft.schedule.endAt,
  }
  const cost = useCostEstimate(costInput, step === 'review')
  const expected = cost.data?.total ?? null

  const validate = (s: Step): string | ScheduleError | null => {
    if (s === 'basics') {
      if (draft.name.trim().length < 3) return 'campaign.wizard.err.name'
      if (draft.type === 'EVENT' && !draft.eventTemplate) return 'campaign.wizard.err.eventTemplate'
    }
    if (s === 'audience') {
      if (inherited) {
        if (draft.parentCampaignId == null) return 'campaign.wizard.err.chainSource'
        if (!draft.inheritType) return 'campaign.wizard.err.inheritType'
      } else if (!draft.segmentId) return 'campaign.wizard.err.segment'
      const n = Number(draft.testLimit)
      if (draft.mode === 'TEST' && !(Number.isInteger(n) && n >= 1 && n <= testMax)) return { key: 'campaign.wizard.err.testLimit', values: { max: fmtNumber(testMax) } }
    }
    if (s === 'actions') return validateActions(actionGroups, availableSenders)
    if (s === 'schedule' && inherited) {
      const e = validateRelative(draft.schedule)
      if (e) return e
      // Lỗi theo kỳ chỉ tính khi bản xem trước ứng với đúng lịch đang nhập (BE kiểm lại lúc lưu)
      const err = chainPreview.data?.error
      if (err && err !== 'INCOMPLETE' && relativeKey === JSON.stringify(relativeForSave(draft.schedule))) {
        return { key: 'campaign.wizard.err.relativeInvalid', values: { reason: t(`chain.runError.${err}`) } }
      }
      return null
    }
    if (s === 'schedule') return validateSchedule(draft.schedule)
    // Điều kiện đạt chỉ dùng ở chế độ tự động; BE cũng bỏ qua ở chế độ khác. Kế thừa: mục tiêu lấy theo gốc
    if (s === 'goal' && !inherited && draft.goal.mode === 'AUTO_OCS' && !(draft.goal.conditions ?? []).every(isComplete)) return 'campaign.wizard.err.goalCondition'
    if (s === 'review' && expected != null && draft.budget.max != null && draft.budget.max > 0 && draft.budget.max < expected) return 'campaign.wizard.err.budget'
    return null
  }

  /**
   * Lưu nháp chỉ cần tên ≥ 3 ký tự (user 2026-12-22); các bước khác kiểm khi gửi duyệt (BE kiểm lại cả hai). Chiến dịch
   * kế thừa phải có nguồn: thiếu nguồn thì BE lưu thành chiến dịch thường.
   */
  const validateDraft = (): { step: Step; err: string } | null => {
    if (draft.name.trim().length < 3) return { step: 'basics', err: 'campaign.wizard.err.name' }
    if (inherited && draft.parentCampaignId == null) return { step: 'audience', err: 'campaign.wizard.err.chainSource' }
    return null
  }
  const incomplete = new Set(STEPS.filter((s) => validate(s) != null))

  const errText = (e: string | ScheduleError) => (typeof e === 'string' ? t(e) : t(e.key, e.values))
  const go = (to: Step) => {
    setError(null)
    setStep(to)
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }
  const next = () => {
    const err = validate(step)
    if (err) return setError(errText(err))
    setDone((d) => new Set(d).add(step))
    go(STEPS[STEPS.indexOf(step) + 1])
  }

  /**
   * Lưu (nháp / gửi duyệt). `spawn` = "Lưu và tạo chiến dịch kế thừa (tiếp)": lưu nháp rồi mở wizard kế thừa từ chiến dịch
   * vừa lưu. Chiến dịch thuộc chuỗi: gửi duyệt hỏi P-01 (cả chuỗi), lưu nháp khi chuỗi đang chờ duyệt hỏi P-05.
   */
  const submit = (submitForApproval: boolean, opts: { spawn?: boolean } = {}) => {
    const action = submitForApproval
      ? t('notify.action.campaignSubmit')
      : editId
        ? t('notify.action.campaignUpdate')
        : t('notify.action.campaignCreate')
    const fail = (s: Step, err: string | ScheduleError) => {
      setStep(s)
      const msg = errText(err)
      notifyFail(action, msg)
      setError(msg)
    }
    if (submitForApproval) {
      // Gửi duyệt: mọi bước phải đủ — dừng ở bước đầu tiên còn thiếu
      const s = STEPS.find((x) => validate(x) != null)
      if (s) return fail(s, validate(s)!)
    } else {
      const d = validateDraft()
      if (d) return fail(d.step, d.err)
    }
    setError(null)
    const payload: CampaignInput = {
      ...draft,
      actionGroups,
      type: inherited ? 'STATIC' : draft.type,
      segmentId: inherited ? null : draft.segmentId,
      parentCampaignId: inherited ? draft.parentCampaignId : null,
      inheritType: inherited ? draft.inheritType : null,
      schedule: inherited ? relativeForSave({ ...draft.schedule, silentHours: silent }) : scheduleForSave({ ...draft.schedule, silentHours: silent }),
      // nháp chưa nhập giới hạn chạy thử → null (Number(null) = 0 bị BE từ chối)
      testLimit: draft.mode === 'TEST' && draft.testLimit != null && String(draft.testLimit).trim() !== '' && Number.isFinite(Number(draft.testLimit)) ? Number(draft.testLimit) : null,
      eventTemplate: !inherited && draft.type === 'EVENT' ? draft.eventTemplate : null,
      channels: actionChannels,
      targetCount: inherited ? 0 : target,
      startAt: inherited ? null : draft.schedule.type === 'NOW' ? new Date().toISOString() : draft.schedule.startAt,
      endAt: inherited ? null : draft.schedule.endAt,
      budget: { ...draft.budget, expected: expected ?? draft.budget.expected },
    }
    const run = (confirmAffected: boolean) =>
      save.mutate(
        { ...payload, id: editId ?? undefined, submit: submitForApproval, confirmAffected },
        {
          onSuccess: (c) => {
            notifyOk(action, c.name)
            if (opts.spawn && c.groupId != null) {
              navigate(`/campaigns/new?group=${c.groupId}&inherit=1&parent=${c.id}`, { replace: true })
            } else {
              navigate(backTo(c.id), { replace: true })
            }
          },
          onError: (e) => {
            // 409 tên trùng → về bước Thông tin chung, báo thêm ngay ở trường Tên; bản nháp giữ nguyên
            if (e instanceof ApiError && e.statusCode === 'CAMPAIGN_NAME_DUPLICATE') {
              setNameError(e.message)
              setStep('basics')
            }
            // P-09: thay đổi làm chiến dịch phía sau không còn hợp lệ → hỏi "Vẫn lưu" (BE gắn nhãn Cần sửa)
            if (e instanceof ApiError && e.statusCode === 'CHAIN_AFFECTED') {
              return setChainDialog({ kind: 'p09', message: e.message, run: () => run(true) })
            }
            // P-06: chuỗi vừa được duyệt trong lúc sửa → tải lại để biết, báo thay đổi chưa được lưu
            if (e instanceof ApiError && e.statusCode === 'CHAIN_LOCKED' && editId) {
              existing.refetch().then((r) => {
                const phase = r.data?.chain?.phase
                if (phase === 'ACTIVE' || phase === 'FINISHED') setChainDialog({ kind: 'p06' })
              })
            }
            // 400 kèm errors (vd đầu số tắt, testLimit): errorReason nối chi tiết từng lỗi sau "Dữ liệu nhập không hợp lệ"
            notifyFail(action, e)
          },
        },
      )
    if (submitForApproval && (inherited || chain)) return setChainDialog({ kind: 'p01', run: () => run(false) })
    if (!submitForApproval && chain?.phase === 'PENDING') return setChainDialog({ kind: 'p05', run: () => run(false) })
    run(false)
  }

  const sch = draft.schedule
  const scheduleSummary = (
    <>
      {t(`campaign.wizard.schedule.${sch.type}`)}
      {inherited && ` · ${describeRelative(sch, t)}`}
      {!inherited && sch.type !== 'NOW' && sch.startAt && ` · ${fmtDateTime(sch.startAt)}${sch.endAt ? ` → ${fmtDateTime(sch.endAt)}` : ''}`}
      {silent.enabled && ` · ${t('campaign.wizard.silent')} ${silent.from}–${silent.to}`}
      {sch.type === 'RECURRING' &&
        (sch.frames ?? []).map((f, i) => (
          <span key={i} className="block font-normal text-muted-foreground">
            {t('campaign.wizard.frame', { n: i + 1 })}: {describeFrame(f, !!sch.advanced, t)}
          </span>
        ))}
    </>
  )

  const newTitle = inherited ? t('chain.wizard.newInheritTitle') : t('campaign.wizard.newTitle')
  const canSpawn = can('CAMPAIGN_CREATE') && canSpawnInherited({ ...draft, parentCampaignId: inherited ? draft.parentCampaignId : null })

  if (editId && existing.isLoading) return <Skeleton className="h-96 w-full rounded-xl" />
  // SRS BR-08.9: Thành viên mở thẳng URL sửa chiến dịch của người khác → báo luôn, không để điền xong mới bị 403
  if (existing.data && !mayOperate(existing.data.createdBy)) {
    return (
      <EmptyState
        icon={<Lock />}
        title={t('campaign.ops.notOwner')}
        action={<Button variant="outline" asChild><Link to={`/campaigns/${existing.data.id}`}>{t('common.back')}</Link></Button>}
      />
    )
  }

  return (
    <>
      <PageHeader
        crumbs={[{ label: t('nav.campaigns'), to: '/campaigns' }, { label: editId ? t('campaign.wizard.editTitle') : newTitle }]}
        icon={inherited ? <GitBranch /> : draft.mode === 'TEST' ? <FlaskConical /> : <Rocket />}
        title={editId ? draft.name || t('campaign.wizard.editTitle') : newTitle}
        description={
          <span className="flex items-center gap-2">
            <Badge variant={draft.mode === 'TEST' ? 'info' : 'brand'}>{t(`campaign.mode.${draft.mode}`)}</Badge>
            {t('campaign.wizard.subtitle')}
          </span>
        }
        actions={
          <Button variant="ghost" asChild>
            <Link to={backTo()}>{t('common.cancel')}</Link>
          </Button>
        }
      />
      {/* Màn hẹp: cột minmax(0,1fr) để thanh bước cuộn ngang trong khung thay vì nới cả trang (cột auto nở theo nhãn nowrap) */}
      <div className="grid grid-cols-[minmax(0,1fr)] gap-6 lg:grid-cols-[240px_minmax(0,1fr)]">
        <aside className="lg:sticky lg:top-24 lg:self-start">
          <Stepper step={step} done={done} incomplete={incomplete} onGo={go} />
        </aside>

        <div className="min-w-0">
          <Card>
            <CardContent className="p-6 md:p-8">
              <div className="mb-6">
                <h2 className="text-lg font-semibold">{t(`campaign.wizard.steps.${step}`)}</h2>
                <p className="mt-1 text-sm text-muted-foreground">
                  {step === 'actions' && draft.mode === 'OFFICIAL' ? t('campaign.wizard.stepDesc.actionsOfficial') : t(`campaign.wizard.stepDesc.${step}`)}
                </p>
              </div>

              {step === 'basics' && (
                <BasicsStep
                  draft={draft}
                  set={set}
                  nameError={nameError}
                  inherited={inherited}
                  groupLocked={groupLocked}
                  onNameChange={(v) => {
                    set('name', v)
                    setNameError(null)
                  }}
                />
              )}

              {step === 'audience' && (
                <div className="@container grid gap-5">
                  {!editId && draft.groupId != null && <AudienceModeCards value={audienceMode} onChange={switchAudience} inheritAllowed={urlGroup != null} />}
                  {inherited ? (
                    <InheritAudience
                      groupId={draft.groupId}
                      campaignId={editId}
                      name={draft.name}
                      parentId={draft.parentCampaignId}
                      inheritType={draft.inheritType}
                      sourceLocked={chain?.phase === 'PENDING'}
                      initialSource={existing.data?.parentCampaign}
                      onSource={(s) =>
                        setDraft((d) => ({ ...d, parentCampaignId: s.id, inheritType: d.inheritType === 'FAILED_DELIVERY' && !s.hasWhatsapp ? null : d.inheritType }))
                      }
                      onInheritType={(v) => set('inheritType', v)}
                    />
                  ) : (
                    <>
                      <SegmentPicker value={draft.segmentId} onChange={(id) => set('segmentId', id)} />
                      <p className="text-sm text-muted-foreground">
                        {t('campaign.wizard.noSegment')}{' '}
                        {can('SEGMENT_VIEW') && can('SEGMENT_MANAGE') && (
                          <Link to="/segments/new" className="font-medium text-link hover:underline">
                            {t('segment.create')}
                          </Link>
                        )}
                      </p>
                    </>
                  )}
                  {draft.mode === 'TEST' && (
                    <Field label={t('campaign.wizard.testLimit')} required hint={t('campaign.wizard.testLimitHint', { max: fmtNumber(testMax) })} className="max-w-sm">
                      <Input type="number" min={1} max={testMax} step={1} value={draft.testLimit ?? ''} onChange={(e) => set('testLimit', e.target.value === '' ? null : Number(e.target.value))} />
                    </Field>
                  )}
                  <div className="border-t pt-5">
                    <ExcludeCampaignsField
                      value={excluded}
                      excludeId={editId}
                      onChange={(v) => {
                        setExcluded(v)
                        set('excludeCampaignIds', v.map((c) => c.id))
                      }}
                    />
                  </div>
                </div>
              )}

              {step === 'actions' && <ActionsStep mode={draft.mode} groups={draft.actionGroups} defaultSms={defaultSms} onChange={(g) => set('actionGroups', g)} />}

              {step === 'schedule' && (
                <div className="grid gap-6">
                  {inherited ? (
                    <RelativeScheduleStep parentId={draft.parentCampaignId} schedule={draft.schedule} onChange={setSchedule} preview={chainPreview.data} loading={chainPreview.isLoading} />
                  ) : (
                    <ScheduleStep schedule={draft.schedule} onChange={setSchedule} />
                  )}
                  <div className="flex flex-wrap items-center gap-4 rounded-xl border p-4">
                    <Switch
                      checked={silent.enabled}
                      onCheckedChange={(on) =>
                        // bật khi chiến dịch chưa có khung giờ riêng → lấy giờ hệ thống, không lấy hằng
                        setSchedule({ silentHours: draft.schedule.silentHours ? { ...draft.schedule.silentHours, enabled: on } : { from: systemSilent.from, to: systemSilent.to, enabled: on } })
                      }
                    />
                    <div className="min-w-0 flex-1">
                      <div className="text-sm font-medium">{t('campaign.wizard.silent')}</div>
                      <div className="text-xs text-muted-foreground">{t('campaign.wizard.silentDesc', { from: systemSilent.from, to: systemSilent.to })}</div>
                    </div>
                    {silent.enabled && (
                      <div className="flex items-center gap-2">
                        <Input type="time" className="w-28" value={silent.from} onChange={(e) => setSilent({ from: e.target.value })} />
                        <span className="text-muted-foreground">→</span>
                        <Input type="time" className="w-28" value={silent.to} onChange={(e) => setSilent({ to: e.target.value })} />
                      </div>
                    )}
                  </div>
                </div>
              )}

              {step === 'goal' && inherited && (
                <div className="grid gap-6">
                  <div className="flex items-start gap-3 rounded-xl border bg-muted/40 p-4">
                    <Lock className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
                    <div className="grid gap-1 text-sm">
                      <span className="font-medium">{t('chain.goal.inherited')}</span>
                      <span className="text-muted-foreground">{t('chain.goal.inheritedDesc', { root: rootName ?? '…' })}</span>
                    </div>
                  </div>
                  <div className="grid gap-4 md:grid-cols-2">
                    <Field label={t('campaign.wizard.attribution')} hint={t('campaign.wizard.attributionHint')}>
                      <Input type="number" min={1} step="any" value={draft.goal.attributionWindowDays} onChange={(e) => set('goal', { ...draft.goal, attributionWindowDays: Math.max(1, Number(e.target.value) || 1) })} />
                    </Field>
                    <Field label={t('campaign.wizard.maxNoResponse')} hint={t('campaign.wizard.maxNoResponseHint')}>
                      <Input type="number" min={0} step="any" value={draft.goal.maxNoResponse ?? ''} onChange={(e) => set('goal', { ...draft.goal, maxNoResponse: e.target.value ? Number(e.target.value) : null })} />
                    </Field>
                    <label className="flex items-center gap-3 text-sm md:col-span-2">
                      <Switch checked={draft.goal.stopOnGoal} onCheckedChange={(v) => set('goal', { ...draft.goal, stopOnGoal: v })} />
                      {t('campaign.wizard.stopOnGoal')}
                    </label>
                  </div>
                </div>
              )}

              {step === 'goal' && !inherited && (
                <div className="grid gap-6">
                  <Field label={t('campaign.goalCategory.label')} hint={t('campaign.goalCategory.hint')} className="max-w-md">
                    <Select
                      value={draft.goal.categoryId ? String(draft.goal.categoryId) : ''}
                      onValueChange={(v) => set('goal', { ...draft.goal, categoryId: v ? Number(v) : null })}
                      allLabel={t('campaign.goalCategory.none')}
                      options={goalOptions}
                      aria-label={t('campaign.goalCategory.label')}
                    />
                  </Field>
                  <RadioGroup value={draft.goal.mode} onValueChange={(v) => set('goal', { ...draft.goal, mode: v as CampaignInput['goal']['mode'] })} className="grid gap-3 md:grid-cols-3">
                    {(['AUTO_OCS', 'MANUAL_FILE', 'NONE'] as const).map((k) => (
                      <RadioCard key={k} value={k} title={t(`campaign.wizard.goal.${k}`)} description={t(`campaign.wizard.goal.${k}_desc`)} />
                    ))}
                  </RadioGroup>
                  {draft.goal.mode !== 'NONE' && (
                    <div className="grid gap-4 md:grid-cols-2">
                      {draft.goal.mode === 'AUTO_OCS' && (
                        <div className="md:col-span-2">
                          <GoalConditions conditions={draft.goal.conditions ?? []} onChange={(c) => set('goal', { ...draft.goal, conditions: c })} />
                        </div>
                      )}
                      <Field label={t('campaign.wizard.goalDesc')} className="md:col-span-2">
                        <Textarea rows={2} value={draft.goal.description} onChange={(e) => set('goal', { ...draft.goal, description: e.target.value })} placeholder={t('campaign.wizard.goalDescPh')} />
                      </Field>
                      <Field label={t('campaign.wizard.attribution')} hint={t('campaign.wizard.attributionHint')}>
                        <Input type="number" min={1} step="any" value={draft.goal.attributionWindowDays} onChange={(e) => set('goal', { ...draft.goal, attributionWindowDays: Math.max(1, Number(e.target.value) || 1) })} />
                      </Field>
                      <Field label={t('campaign.wizard.maxNoResponse')} hint={t('campaign.wizard.maxNoResponseHint')}>
                        <Input type="number" min={0} step="any" value={draft.goal.maxNoResponse ?? ''} onChange={(e) => set('goal', { ...draft.goal, maxNoResponse: e.target.value ? Number(e.target.value) : null })} />
                      </Field>
                      <label className="flex items-center gap-3 text-sm md:col-span-2">
                        <Switch checked={draft.goal.stopOnGoal} onCheckedChange={(v) => set('goal', { ...draft.goal, stopOnGoal: v })} />
                        {t('campaign.wizard.stopOnGoal')}
                      </label>
                    </div>
                  )}
                </div>
              )}

              {step === 'review' && (
                <div className="grid gap-6">
                  <div className="grid gap-4 md:grid-cols-3">
                    <div className="rounded-xl border bg-muted/40 p-4">
                      <div className="text-xs text-muted-foreground">{t('metric.target')}</div>
                      {inherited ? (
                        <>
                          <div className="mt-1 text-xl font-semibold">{t('chain.lockedAtRun')}</div>
                          <div className="mt-0.5 truncate text-xs text-muted-foreground">{sourceName ? t('chain.wizard.inheritFrom', { name: sourceName }) : '—'}</div>
                        </>
                      ) : (
                        <>
                          <div className="mt-1 text-xl font-semibold tabular">{fmtNumber(target)}</div>
                          <div className="mt-0.5 truncate text-xs text-muted-foreground">{segment?.name}</div>
                        </>
                      )}
                    </div>
                    <div className="rounded-xl border bg-muted/40 p-4">
                      <div className="text-xs text-muted-foreground">{t('campaign.wizard.expectedCost')}</div>
                      {cost.data ? (
                        <>
                          <div className="mt-1 text-xl font-semibold tabular" data-testid="expected-cost">{fmtKip(cost.data.total)}</div>
                          <div className="mt-0.5 truncate text-xs text-muted-foreground">{cost.data.priceQuoteName ?? t('campaign.wizard.noPrice')}</div>
                        </>
                      ) : cost.isError ? (
                        <div className="mt-1 text-sm text-danger">{t('campaign.cost.error')}</div>
                      ) : (
                        <>
                          <Skeleton className="mt-1.5 h-6 w-28" />
                          <Skeleton className="mt-1.5 h-3 w-20" />
                        </>
                      )}
                    </div>
                    <Field label={t('campaign.wizard.maxBudget')} hint={t('campaign.wizard.maxBudgetHint')}>
                      <Input type="number" min={0} step="any" value={draft.budget.max ?? ''} onChange={(e) => set('budget', { ...draft.budget, max: e.target.value ? Number(e.target.value) : null })} placeholder={expected != null ? String(expected) : ''} />
                    </Field>
                  </div>
                  {cost.data && <CostBreakdown cost={cost.data} grouped={draft.mode === 'TEST'} />}
                  <dl className="grid gap-x-8 gap-y-3 rounded-xl border p-5 text-sm md:grid-cols-2">
                    {(
                      [
                        [t('campaign.wizard.name'), draft.name],
                        [t('campaign.wizard.steps.basics'), `${t(`campaign.mode.${draft.mode}`)} · ${t(`campaign.type.${draft.type}`)}`],
                        ...(inherited
                          ? [
                              [
                                t('chain.col.source'),
                                <span key="src" className="inline-flex flex-wrap items-center gap-2">
                                  {sourceName ?? '—'}
                                  <InheritTag type={draft.inheritType} />
                                </span>,
                              ],
                            ]
                          : []),
                        [t('campaign.wizard.steps.schedule'), scheduleSummary],
                        [t('campaign.wizard.steps.goal'), inherited ? t('chain.goal.inherited') : t(`campaign.wizard.goal.${draft.goal.mode}`)],
                        [t('campaign.goalCategory.label'), goalCategoryName ?? t('campaign.goalCategory.none')],
                        [t('campaign.exclude.title'), excluded.length ? excluded.map(campaignRefLabel).join(', ') : t('campaign.exclude.empty')],
                      ] as [string, React.ReactNode][]
                    ).map(([k, v]) => (
                      <div key={k}>
                        <dt className="text-xs text-muted-foreground">{k}</dt>
                        <dd className="mt-0.5 font-medium">{v}</dd>
                      </div>
                    ))}
                    <div className="md:col-span-2">
                      <dt className="text-xs text-muted-foreground">{t('campaign.wizard.steps.actions')}</dt>
                      <dd className="mt-1.5 flex flex-wrap gap-2">
                        {actionGroups.map((g) => (
                          <span key={g.id} className="rounded-lg border px-2.5 py-1 text-xs">
                            {/* Chính thức một nhóm nhận cả tệp: chỉ liệt kê chuỗi hành động, không tên nhóm / phân bổ */}
                            {draft.mode === 'TEST' && (
                              <>
                                <b>{g.name}</b> {g.allocationPercent}% ·{' '}
                              </>
                            )}
                            {g.isControl ? t('campaign.wizard.control') : g.actions.map((a) => t(`actionType.${a.type}`)).join(' → ')}
                          </span>
                        ))}
                      </dd>
                      <ChannelChips className="mt-2" channels={actionChannels} />
                    </div>
                  </dl>

                  {/* Bắn tin thử (YC bổ sung 6, whitelist BR-06.17) */}
                  <TestSendPanel campaignId={editId ?? undefined} actionGroups={actionGroups} />
                </div>
              )}

              {error && (
                <p role="alert" className="mt-6 rounded-lg border border-danger/20 bg-danger-soft px-3 py-2.5 text-sm text-danger">
                  {error}
                </p>
              )}
            </CardContent>
            <div className="flex items-center gap-2 border-t px-6 py-4 md:px-8">
              <Button variant="ghost" disabled={step === 'basics'} onClick={() => go(STEPS[STEPS.indexOf(step) - 1])}>
                <ArrowLeft />
                {t('common.back')}
              </Button>
              <div className="ml-auto flex gap-2">
                <Button variant="outline" onClick={() => submit(false)} loading={save.isPending && !save.variables?.submit} disabled={save.isPending}>
                  {t('campaign.wizard.saveDraft')}
                </Button>
                {step === 'review' && canSpawn && (
                  <Button variant="outline" onClick={() => submit(false, { spawn: true })} disabled={save.isPending}>
                    <GitBranch />
                    {inherited ? t('chain.wizard.saveAndInheritNext') : t('chain.wizard.saveAndInherit')}
                  </Button>
                )}
                {step === 'review' ? (
                  <Button onClick={() => submit(true)} loading={save.isPending && !!save.variables?.submit} disabled={save.isPending}>
                    <Send />
                    {t('campaign.wizard.submit')}
                  </Button>
                ) : (
                  <Button onClick={next}>
                    {t('common.next')}
                    <ArrowRight />
                  </Button>
                )}
              </div>
            </div>
          </Card>
        </div>
      </div>

      {chainDialog && (chainDialog.kind === 'p01' || chainDialog.kind === 'p05') && (
        <ConfirmDialog
          open
          onOpenChange={(o) => !o && setChainDialog(null)}
          title={t(`chain.${chainDialog.kind}.title`)}
          description={t(`chain.${chainDialog.kind}.desc`)}
          confirmLabel={t(`chain.${chainDialog.kind}.confirm`)}
          onConfirm={() => {
            chainDialog.run()
            setChainDialog(null)
          }}
        />
      )}
      {chainDialog?.kind === 'p09' && (
        <ConfirmDialog
          open
          onOpenChange={(o) => !o && setChainDialog(null)}
          title={t('chain.p09.title')}
          description={chainDialog.message}
          cancelLabel={t('chain.p09.cancel')}
          confirmLabel={t('chain.p09.confirm')}
          onConfirm={() => {
            chainDialog.run()
            setChainDialog(null)
          }}
        />
      )}
      <NoticeDialog
        open={chainDialog?.kind === 'p06'}
        onOpenChange={(o) => {
          if (!o) {
            setChainDialog(null)
            navigate(backTo(editId ?? undefined), { replace: true })
          }
        }}
        title={t('chain.p06.title')}
        description={t('chain.p06.desc')}
      />
    </>
  )
}

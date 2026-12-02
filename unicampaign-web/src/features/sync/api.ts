/*
 * Đồng bộ dữ liệu (chỉ SUPER_ADMIN) — /admin/sync: CSDL nguồn, tiến trình, phụ thuộc, xem trước SQL, cron, lịch sử chạy.
 * Query key đều nằm dưới ['sync', …]; không chứa workspace id vì dữ liệu là toàn hệ thống.
 */
import * as React from 'react'
import { keepPreviousData, useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query'
import { cleanParams, download, request, requestPage } from '@/api/client'
import type {
  SyncConnectionTest,
  SyncCronPreview,
  SyncDatabase,
  SyncDatabaseInput,
  SyncDependency,
  SyncDependencyInput,
  SyncHistoryQuery,
  SyncProcess,
  SyncProcessDetail,
  SyncProcessInput,
  SyncRun,
  SyncSqlPreview,
} from '@/api/types'

const BASE = '/admin/sync'

export const syncKeys = {
  databases: (includeArchived: boolean) => ['sync', 'databases', includeArchived] as const,
  processes: (includeArchived: boolean) => ['sync', 'processes', includeArchived] as const,
  process: (id: number | null) => ['sync', 'process', id] as const,
  preview: (id: number | null) => ['sync', 'preview', id] as const,
  history: (q: SyncHistoryQuery) => ['sync', 'history', q] as const,
  run: (id: number | null) => ['sync', 'run', id] as const,
  cron: (expr: string, count: number) => ['sync', 'cron', expr, count] as const,
}

/** Sau khi chạy / sửa tiến trình: danh sách, chi tiết (mọi tiến trình — phụ thuộc hai chiều) và lịch sử. */
function invalidateProcesses(qc: QueryClient) {
  return Promise.all([
    qc.invalidateQueries({ queryKey: ['sync', 'processes'] }),
    qc.invalidateQueries({ queryKey: ['sync', 'process'] }),
    qc.invalidateQueries({ queryKey: ['sync', 'history'] }),
    // số tiến trình đang dùng của CSDL nguồn
    qc.invalidateQueries({ queryKey: ['sync', 'databases'] }),
  ])
}

// ═════════════════════ CSDL nguồn ═════════════════════
export function useSyncDatabases(includeArchived = false) {
  return useQuery({
    queryKey: syncKeys.databases(includeArchived),
    queryFn: () => request<SyncDatabase[]>({ url: `${BASE}/databases`, params: { includeArchived } }),
    placeholderData: keepPreviousData,
  })
}

export function useSaveSyncDatabase() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, body }: { id?: number; body: SyncDatabaseInput }) =>
      request<SyncDatabase>({ url: id ? `${BASE}/databases/${id}` : `${BASE}/databases`, method: id ? 'PUT' : 'POST', data: body }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['sync'] }),
  })
}

/** archive = DELETE (xoá mềm) · unarchive = khôi phục */
export function useArchiveSyncDatabase() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, archive }: { id: number; archive: boolean }) =>
      request<SyncDatabase>(archive ? { url: `${BASE}/databases/${id}`, method: 'DELETE' } : { url: `${BASE}/databases/${id}/unarchive`, method: 'POST' }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['sync'] }),
  })
}

export function useTestSyncDatabase() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => request<SyncConnectionTest>({ url: `${BASE}/databases/${id}/test-connection`, method: 'POST', timeout: 90_000 }),
    onSettled: () => qc.invalidateQueries({ queryKey: ['sync', 'databases'] }),
  })
}

// ═════════════════════ Tiến trình ═════════════════════
/** Tự làm mới 3 giây/lần khi có tiến trình đang chạy (kể cả lần chạy theo lịch). */
export function useSyncProcesses(includeArchived = false) {
  return useQuery({
    queryKey: syncKeys.processes(includeArchived),
    queryFn: () => request<SyncProcess[]>({ url: `${BASE}/processes`, params: { includeArchived } }),
    placeholderData: keepPreviousData,
    refetchInterval: (q) => (q.state.data?.some((p) => p.lastStatus === 'RUNNING') ? 3000 : false),
  })
}

export function useSyncProcess(id: number | null) {
  return useQuery({
    queryKey: syncKeys.process(id),
    queryFn: () => request<SyncProcessDetail>({ url: `${BASE}/processes/${id}` }),
    enabled: id != null && Number.isFinite(id),
    refetchInterval: (q) => (q.state.data?.lastStatus === 'RUNNING' ? 5000 : false),
  })
}

export function useSaveSyncProcess() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, body }: { id?: number; body: SyncProcessInput }) =>
      request<SyncProcess>({ url: id ? `${BASE}/processes/${id}` : `${BASE}/processes`, method: id ? 'PUT' : 'POST', data: body }),
    onSuccess: (_, v) => {
      // SQL / bảng đích / cách nạp có thể đã đổi → bản xem trước cũ không còn đúng
      if (v.id) qc.removeQueries({ queryKey: syncKeys.preview(v.id) })
      return invalidateProcesses(qc)
    },
  })
}

export function useArchiveSyncProcess() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, archive }: { id: number; archive: boolean }) =>
      request<SyncProcess>(archive ? { url: `${BASE}/processes/${id}`, method: 'DELETE' } : { url: `${BASE}/processes/${id}/unarchive`, method: 'POST' }),
    onSuccess: () => invalidateProcesses(qc),
  })
}

export interface RunArgs {
  id: number
  /** chạy lại lần FAILED / BLOCKED (dùng lại ngày dữ liệu của lần đó) */
  retryOf?: number
  /** bỏ qua kiểm tra phụ thuộc, thay lần chạy RUNNING đang treo */
  force?: boolean
}
/** Trả về lần chạy RUNNING (nạp nền) hoặc BLOCKED; đang chạy → 409 SYNC_ALREADY_RUNNING. */
export function useRunSyncProcess() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ id, retryOf, force }: RunArgs) =>
      request<SyncRun>({ url: `${BASE}/processes/${id}/run`, method: 'POST', params: cleanParams({ retryOf, force: force || undefined }) }),
    onSuccess: (run) => {
      // Gieo sẵn cache để màn theo dõi thấy ngay trạng thái RUNNING rồi mới bắt đầu hỏi lại
      qc.setQueryData(syncKeys.run(run.id), run)
      return invalidateProcesses(qc)
    },
  })
}

/**
 * Theo dõi một lần chạy: hỏi lại 2 giây/lần khi còn RUNNING. Lúc vừa xong (RUNNING → trạng thái cuối) làm mới
 * danh sách / chi tiết / lịch sử ngay trong queryFn để mọi màn đang mở đều cập nhật, kể cả khi người dùng đã rời trang.
 */
export function useSyncRun(id: number | null) {
  const qc = useQueryClient()
  return useQuery({
    queryKey: syncKeys.run(id),
    queryFn: async () => {
      const prev = qc.getQueryData<SyncRun>(syncKeys.run(id))
      const next = await request<SyncRun>({ url: `${BASE}/history/${id}` })
      if (prev?.status === 'RUNNING' && next.status !== 'RUNNING') void invalidateProcesses(qc)
      return next
    },
    enabled: id != null && Number.isFinite(id),
    refetchInterval: (q) => (q.state.data?.status === 'RUNNING' ? 2000 : false),
  })
}

// ───── Xem trước SQL / bảng đích ─────
/** Đọc metadata nguồn — có thể lỗi 400 SYNC_SOURCE_ERROR (hiện message). Chỉ gọi khi người dùng bấm. */
export function useSyncSqlPreview(id: number | null, enabled: boolean) {
  return useQuery({
    queryKey: syncKeys.preview(id),
    queryFn: () => request<SyncSqlPreview>({ url: `${BASE}/processes/${id}/sql-preview`, timeout: 90_000 }),
    enabled: enabled && id != null,
    retry: false,
    staleTime: 0,
    refetchOnWindowFocus: false,
  })
}

export function useCreateTargetTable() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => request<SyncSqlPreview>({ url: `${BASE}/processes/${id}/create-target-table`, method: 'POST', timeout: 90_000 }),
    onSuccess: (pv, id) => qc.setQueryData(syncKeys.preview(id), pv),
  })
}

// ───── Phụ thuộc ─────
export function useSyncDependencyMutations(processId: number) {
  const qc = useQueryClient()
  const onSuccess = () => invalidateProcesses(qc)
  const add = useMutation({
    mutationFn: (body: SyncDependencyInput) => request<SyncDependency>({ url: `${BASE}/processes/${processId}/dependencies`, method: 'POST', data: body }),
    onSuccess,
  })
  const update = useMutation({
    mutationFn: ({ depId, ...body }: SyncDependencyInput & { depId: number }) =>
      request<SyncDependency>({ url: `${BASE}/processes/${processId}/dependencies/${depId}`, method: 'PUT', data: body }),
    onSuccess,
  })
  const remove = useMutation({
    mutationFn: (depId: number) => request<null>({ url: `${BASE}/processes/${processId}/dependencies/${depId}`, method: 'DELETE' }),
    onSuccess,
  })
  return { add, update, remove }
}

// ───── Cron ─────
/** Kiểm tra cron + các lần chạy tới (giờ Lào). Biểu thức rỗng → không gọi. */
export function useCronPreview(expr: string, count = 5) {
  const e = expr.trim()
  return useQuery({
    queryKey: syncKeys.cron(e, count),
    queryFn: () => request<SyncCronPreview>({ url: `${BASE}/cron/preview`, params: { expr: e, count } }),
    enabled: e.length > 0,
    staleTime: 60_000,
    placeholderData: keepPreviousData,
  })
}

/** Giá trị trễ `delay` ms — dùng cho ô cron gõ tay (setState trong callback hẹn giờ, không đồng bộ trong effect). */
export function useDebounced<T>(value: T, delay = 400): T {
  const [v, setV] = React.useState(value)
  React.useEffect(() => {
    const id = setTimeout(() => setV(value), delay)
    return () => clearTimeout(id)
  }, [value, delay])
  return v
}

// ═════════════════════ Lịch sử ═════════════════════
export function useSyncHistory(q: SyncHistoryQuery) {
  return useQuery({
    queryKey: syncKeys.history(q),
    queryFn: () => requestPage<SyncRun>({ url: `${BASE}/history`, params: cleanParams({ ...q }) }),
    placeholderData: keepPreviousData,
    refetchInterval: (query) => (query.state.data?.items.some((r) => r.status === 'RUNNING') ? 3000 : false),
  })
}

/** .xlsx, cùng bộ lọc với danh sách; > 10.000 dòng → EXPORT_TOO_LARGE (download() đọc envelope trong blob). */
export function exportSyncHistory(q: SyncHistoryQuery) {
  return download(`${BASE}/history/export`, cleanParams({ ...q, page: undefined, size: undefined }), `lich-su-dong-bo-${Date.now()}.xlsx`)
}

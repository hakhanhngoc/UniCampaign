/*
 * Thông báo trong ứng dụng (SRS UC-23, contract §18): lưu theo cặp (workspace, người nhận), đẩy tức thời qua SSE.
 * Query key luôn có workspace id nên khi đổi workspace số đếm / danh sách đi theo workspace mới (BR-23.1).
 */
import * as React from 'react'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { API_BASE, cleanParams, refreshSession, request, requestPage } from '@/api/client'
import type { AppNotification, NotificationFilter, NotificationStreamEvent } from '@/api/types'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'

const useWs = () => useUiStore((s) => s.workspaceId)

/** Dự phòng khi luồng SSE đứt mà chưa nối lại được (proxy cắt, mạng chập chờn). */
const FALLBACK_REFRESH_MS = 60_000

export function useUnreadCount() {
  const ws = useWs()
  return useQuery({
    queryKey: ['notifications', ws, 'count'],
    queryFn: () => request<{ count: number }>({ url: '/notifications/unread-count' }),
    enabled: ws != null,
    refetchInterval: FALLBACK_REFRESH_MS,
  })
}

export function useNotifications(q: { status: NotificationFilter; page: number; size: number }, enabled = true) {
  const ws = useWs()
  return useQuery({
    queryKey: ['notifications', ws, 'list', q],
    queryFn: () => requestPage<AppNotification>({ url: '/notifications', params: cleanParams({ ...q }) }),
    placeholderData: keepPreviousData,
    enabled: enabled && ws != null,
  })
}

function useInvalidateNotifications() {
  const qc = useQueryClient()
  const ws = useWs()
  return () => qc.invalidateQueries({ queryKey: ['notifications', ws] })
}

export function useMarkRead() {
  const inv = useInvalidateNotifications()
  return useMutation({
    mutationFn: (id: number) => request<AppNotification>({ url: `/notifications/${id}/read`, method: 'POST' }),
    onSettled: inv,
  })
}

export function useMarkAllRead() {
  const inv = useInvalidateNotifications()
  return useMutation({
    mutationFn: () => request<{ updated: number }>({ url: '/notifications/read-all', method: 'POST' }),
    onSettled: inv,
  })
}

/** Tách một khối sự kiện SSE ("event:…\ndata:…") thành tên + dữ liệu; dòng chú thích (":ping") bị bỏ qua. */
function parseEvent(block: string): { event: string; data: string } | null {
  let event = 'message'
  const data: string[] = []
  for (const line of block.split(/\r?\n/)) {
    if (!line || line.startsWith(':')) continue
    const i = line.indexOf(':')
    const field = i < 0 ? line : line.slice(0, i)
    const value = i < 0 ? '' : line.slice(i + 1).replace(/^ /, '')
    if (field === 'event') event = value
    else if (field === 'data') data.push(value)
  }
  return data.length || event !== 'message' ? { event, data: data.join('\n') } : null
}

/**
 * Mở luồng `/notifications/stream` (gắn một lần trong AppShell). Dùng fetch thay EventSource vì EventSource không gửi
 * được header Authorization. Mỗi sự kiện `notification` của workspace đang mở → làm mới số đếm + danh sách.
 * Token hết hạn (401) → làm mới token dùng chung với axios rồi nối lại; lỗi khác → nối lại với độ trễ tăng dần (tối đa 30 s).
 * Rời trang (`pagehide`) thì đóng luồng, trang được khôi phục từ back/forward cache (`pageshow` persisted) thì nối lại: Chrome
 * giữ trang cũ trong bfcache cùng fetch đang mở, nên sau ~5 lần chuyển trang toàn phần (gõ URL, mở link cùng tab) các luồng
 * treo chiếm hết 6 kết nối / host và mọi request kế tiếp, kể cả tải HTML, đứng chờ.
 */
export function useNotificationStream() {
  const qc = useQueryClient()
  const loggedIn = useAuthStore((s) => !!s.accessToken)

  React.useEffect(() => {
    if (!loggedIn) return
    let ctrl = new AbortController()
    let timer: ReturnType<typeof setTimeout> | undefined
    let attempt = 0

    const refresh = (ws: number | null) => qc.invalidateQueries({ queryKey: ws == null ? ['notifications'] : ['notifications', ws] })

    // Mỗi lần nối giữ signal của chính nó: luồng cũ bị huỷ (pagehide) không được hẹn nối lại sau khi pageshow đã mở luồng mới.
    const retryLater = (signal: AbortSignal) => {
      if (signal.aborted) return
      const delay = Math.min(30_000, 1_000 * 2 ** attempt++)
      timer = setTimeout(() => void connect(), delay)
    }

    const connect = async (): Promise<void> => {
      const token = useAuthStore.getState().accessToken
      if (!token) return
      const signal = ctrl.signal
      try {
        const res = await fetch(`${API_BASE}/notifications/stream`, {
          headers: { Authorization: `Bearer ${token}`, Accept: 'text/event-stream' },
          cache: 'no-store',
          signal,
        })
        if (res.status === 401) {
          // Refresh hỏng (refresh token hết hạn) → dừng; request axios kế tiếp (số đếm, 60 s) sẽ đưa về trang đăng nhập.
          if (await refreshSession()) return connect()
          return
        }
        if (!res.ok || !res.body) return retryLater(signal)
        attempt = 0
        // Nối (lại) xong: có thể đã lỡ sự kiện trong lúc đứt → tải lại một lần.
        void refresh(null)
        const reader = res.body.pipeThrough(new TextDecoderStream()).getReader()
        let buf = ''
        for (;;) {
          const { value, done } = await reader.read()
          if (done) break
          buf += value
          let m: RegExpExecArray | null
          while ((m = /\r?\n\r?\n/.exec(buf))) {
            const ev = parseEvent(buf.slice(0, m.index))
            buf = buf.slice(m.index + m[0].length)
            if (ev?.event !== 'notification') continue
            try {
              const payload = JSON.parse(ev.data) as NotificationStreamEvent
              if (payload.workspaceId === useUiStore.getState().workspaceId) void refresh(payload.workspaceId)
            } catch {
              /* dữ liệu lạ — bỏ qua */
            }
          }
        }
        retryLater(signal)
      } catch {
        retryLater(signal)
      }
    }

    const stop = () => {
      ctrl.abort()
      clearTimeout(timer)
    }
    const onPageShow = (e: PageTransitionEvent) => {
      if (!e.persisted) return
      ctrl = new AbortController()
      attempt = 0
      void connect()
    }
    window.addEventListener('pagehide', stop)
    window.addEventListener('pageshow', onPageShow)
    void connect()
    return () => {
      stop()
      window.removeEventListener('pagehide', stop)
      window.removeEventListener('pageshow', onPageShow)
    }
  }, [loggedIn, qc])
}

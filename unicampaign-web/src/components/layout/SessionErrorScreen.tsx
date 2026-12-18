import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { LogOut, RotateCw, ServerCrash } from 'lucide-react'
import { ApiError } from '@/api/client'
import { EmptyState } from '@/components/common/EmptyState'
import { Button } from '@/components/ui/button'
import { logout } from '@/features/auth/api'
import { cn } from '@/lib/utils'
import { Brand } from './Brand'

/** Khoảng chờ giữa hai lần tự tải lại /me khi máy chủ chưa phản hồi. */
const AUTO_RETRY_SECONDS = 10

/**
 * /me lỗi mà không phải 401 (401 thì client.ts đã làm mới token hoặc đăng xuất).
 * Trước đây RequireAuth chuyển sang /login nhưng vẫn giữ token, trang đăng nhập thấy token lại chuyển về "/",
 * nên khi BE tắt trang nhảy qua lại liên tục, trắng màn hình và React báo "Maximum update depth exceeded".
 * Giờ dừng ở màn này: lỗi mạng / 5xx thì tự thử lại, người dùng có thể thử lại ngay hoặc đăng xuất.
 */
export function SessionErrorScreen({ error, fetching, onRetry }: { error: unknown; fetching: boolean; onRetry: () => void }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [leaving, setLeaving] = React.useState(false)
  const apiError = error instanceof ApiError ? error : null
  const status = apiError?.status ?? 0
  const unavailable = status === 0 || status >= 500

  // Hẹn lần thử kế tiếp sau mỗi lần tải xong (không chồng request khi máy chủ phản hồi chậm)
  React.useEffect(() => {
    if (!unavailable || fetching || leaving) return
    const id = window.setTimeout(onRetry, AUTO_RETRY_SECONDS * 1000)
    return () => window.clearTimeout(id)
  }, [unavailable, fetching, leaving, onRetry])

  const signOut = async () => {
    setLeaving(true)
    await logout()
    navigate('/login', { replace: true })
  }

  return (
    <div className="grid min-h-screen place-items-center bg-background p-6">
      <div className="w-full max-w-md">
        <Brand className="mb-6 justify-center" />
        <div className="overflow-hidden rounded-2xl border bg-card shadow-sm">
          <EmptyState
            className="pb-10"
            icon={<ServerCrash />}
            title={unavailable ? t('status.unavailableTitle') : t('status.sessionFailedTitle')}
            description={unavailable ? t('status.unavailableDesc') : t('status.sessionFailedDesc')}
            action={
              <div className="flex flex-wrap justify-center gap-2">
                <Button onClick={() => onRetry()} disabled={fetching || leaving}>
                  <RotateCw className={cn(fetching && 'animate-spin')} />
                  {fetching ? t('status.retrying') : t('status.retry')}
                </Button>
                <Button variant="outline" onClick={() => void signOut()} disabled={leaving}>
                  <LogOut />
                  {t('layout.logout')}
                </Button>
              </div>
            }
          />
          {(apiError || unavailable) && (
            <div className="space-y-0.5 border-t bg-muted/40 px-6 py-3 text-center text-xs text-muted-foreground">
              {apiError && (
                <p>
                  {apiError.message}
                  {status >= 500 && apiError.requestId && ` (${t('notify.requestId', { id: apiError.requestId })})`}
                </p>
              )}
              {unavailable && <p>{t('status.autoRetry', { s: AUTO_RETRY_SECONDS })}</p>}
            </div>
          )}
        </div>
      </div>
    </div>
  )
}

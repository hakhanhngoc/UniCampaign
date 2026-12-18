import { useTranslation } from 'react-i18next'
import { Check } from 'lucide-react'
import type { MemberCandidate } from '@/api/types'
import { Badge } from '@/components/ui/badge'
import { cn, initials } from '@/lib/utils'

/**
 * Danh sách tài khoản khớp email / SĐT khi thêm thành viên (SRS BR-14.6, UC-14 trường 8): hiện họ tên + @username để chọn
 * đích danh, không tự chọn. Tài khoản đã khoá hoặc đang là thành viên vẫn hiện (để người dùng hiểu vì sao) nhưng không chọn được.
 */
export function MemberCandidatePicker({
  candidates,
  selected,
  onPick,
}: {
  candidates: MemberCandidate[]
  selected: string
  onPick: (username: string) => void
}) {
  const { t } = useTranslation()
  return (
    <div className="grid gap-1.5">
      <p className="text-xs text-muted-foreground">{t('members.pickAccount', { count: candidates.length })}</p>
      <ul className="max-h-60 divide-y overflow-y-auto rounded-lg border" aria-label={t('members.pickAccountLabel')}>
        {candidates.map((c) => {
          const locked = c.status === 'LOCKED'
          const isMember = c.membership === 'ACTIVE'
          const disabled = locked || isMember
          const picked = selected === c.username
          return (
            <li key={c.username}>
              <button
                type="button"
                disabled={disabled}
                aria-pressed={picked}
                onClick={() => onPick(c.username)}
                className={cn(
                  'flex w-full items-center gap-3 px-3 py-2 text-left transition-colors outline-none focus-visible:bg-muted',
                  picked ? 'bg-accent' : 'hover:bg-muted',
                  disabled && 'cursor-not-allowed opacity-60 hover:bg-transparent',
                )}
              >
                <span className="grid size-8 shrink-0 place-items-center rounded-full bg-muted text-xs font-semibold">{initials(c.fullName ?? c.username)}</span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm font-medium">{c.fullName ?? c.username}</span>
                  <span className="block truncate text-xs text-muted-foreground">@{c.username}</span>
                </span>
                {locked ? (
                  <Badge variant="danger">{t('members.candidateLocked')}</Badge>
                ) : isMember ? (
                  <Badge variant="info">{t('members.candidateMember')}</Badge>
                ) : c.membership === 'REVOKED' ? (
                  <Badge variant="neutral">{t('members.candidateRevoked')}</Badge>
                ) : null}
                {picked && <Check className="size-4 shrink-0 text-brand-600" />}
              </button>
            </li>
          )
        })}
      </ul>
    </div>
  )
}

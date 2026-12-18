import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { Archive, ArchiveRestore, Eye, FilePenLine, MoreHorizontal, RotateCcw } from 'lucide-react'
import type { Segment } from '@/api/types'
import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuSeparator, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { useSegmentOps } from './useSegmentOps'

/** Nút ⋯ trên dòng danh sách tệp. */
export function SegmentMenu({ s }: { s: Segment }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const { ops, run, editConditions, dialogs } = useSegmentOps(s)
  const any = ops.archive || ops.unarchive || ops.rebuild
  // Sự kiện React từ popup (portal) vẫn nổi lên cây component → chặn ở đây để không mở chi tiết khi bấm trong popup
  return (
    <div className="flex justify-end" onClick={(e) => e.stopPropagation()}>
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button variant="ghost" size="icon-sm" aria-label={t('common.actions')}>
            <MoreHorizontal />
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end">
          <DropdownMenuItem onSelect={() => navigate(`/segments/${s.id}`)}>
            <Eye />
            {s.status === 'FAILED' ? t('segment.viewFailure') : t('common.view')}
          </DropdownMenuItem>
          {any && <DropdownMenuSeparator />}
          {ops.rebuild && (
            <DropdownMenuItem onSelect={() => run('rebuild')}>
              <RotateCcw />
              {t('segment.rebuild')}
            </DropdownMenuItem>
          )}
          {ops.rebuildEdit && (
            <DropdownMenuItem onSelect={editConditions}>
              <FilePenLine />
              {t('segment.rebuildEdit')}
            </DropdownMenuItem>
          )}
          {ops.archive && (
            <DropdownMenuItem onSelect={() => run('archive')}>
              <Archive />
              {t('segment.archive')}
            </DropdownMenuItem>
          )}
          {ops.unarchive && (
            <DropdownMenuItem onSelect={() => run('unarchive')}>
              <ArchiveRestore />
              {t('segment.unarchive')}
            </DropdownMenuItem>
          )}
        </DropdownMenuContent>
      </DropdownMenu>
      {dialogs}
    </div>
  )
}

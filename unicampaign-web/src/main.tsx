import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { RouterProvider } from 'react-router-dom'
import { QueryClientProvider } from '@tanstack/react-query'
import { Toaster } from 'sonner'
import '@fontsource-variable/inter'
import '@fontsource-variable/noto-sans-lao'
import './index.css'
import '@/i18n'
import { queryClient } from '@/api/queryClient'
import { TooltipProvider } from '@/components/ui/misc'
import { applyTheme, useUiStore } from '@/stores/ui'
import { router } from './routes'

// Mọi dữ liệu đọc từ BE thật (DB) — không còn MSW mock.
applyTheme(useUiStore.getState().theme)
window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', () => {
  if (useUiStore.getState().theme === 'system') applyTheme('system')
})

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <TooltipProvider delayDuration={200}>
        <RouterProvider router={router} />
        <Toaster position="top-right" richColors closeButton toastOptions={{ className: 'font-sans' }} />
      </TooltipProvider>
    </QueryClientProvider>
  </StrictMode>,
)

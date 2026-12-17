import * as React from 'react'
import { useTranslation } from 'react-i18next'
import { Navigate, useNavigate, useSearchParams } from 'react-router-dom'
import { Eye, EyeOff, Lock, Mail, MessageCircle, MessageSquareText, Phone, ShieldCheck, User } from 'lucide-react'
import logo from '@/assets/unitel-logo.png'
import { errorMessage } from '@/api/client'
import { useLogin, useVsaConfig } from '@/features/auth/api'
import { useAuthStore } from '@/stores/auth'
import { LANGS, LANG_LABEL, type Lang } from '@/i18n'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Tooltip } from '@/components/ui/misc'
import { Brand } from '@/components/layout/Brand'
import { cn } from '@/lib/utils'

function LangSwitch() {
  const { i18n } = useTranslation()
  const cur = (i18n.resolvedLanguage ?? 'vi') as Lang
  return (
    <div className="flex rounded-full border bg-card p-0.5 text-xs shadow-xs">
      {LANGS.map((l) => (
        <button
          key={l}
          onClick={() => void i18n.changeLanguage(l)}
          title={LANG_LABEL[l].label}
          className={cn('cursor-pointer rounded-full px-3 py-1.5 font-medium transition', l === cur ? 'bg-foreground text-background' : 'text-muted-foreground hover:text-foreground')}
        >
          {l.toUpperCase()}
        </button>
      ))}
    </div>
  )
}

/** Vị trí icon kênh trên vòng: r = bán kính theo % khung, deg = góc (0° = bên phải, chiều kim đồng hồ). */
const ORBIT = [
  { icon: MessageSquareText, r: 50, deg: -55 },
  { icon: MessageCircle, r: 50, deg: 35 },
  { icon: Phone, r: 50, deg: 155 },
  { icon: Mail, r: 32, deg: 235 },
].map(({ icon, r, deg }) => {
  const a = (deg * Math.PI) / 180
  return { icon, style: { left: `${50 + r * Math.cos(a)}%`, top: `${50 + r * Math.sin(a)}%` } }
})

/** Hình minh hoạ: logo Unitel ở tâm, các kênh gửi tin (SMS, WhatsApp, USSD, Email) trên hai vòng. */
function ChannelOrbit() {
  return (
    <div className="relative aspect-square w-full max-w-[340px]" aria-hidden>
      <div className="absolute inset-0 rounded-full border border-white/25" />
      <div className="absolute inset-[18%] rounded-full border border-white/20" />
      <div className="absolute inset-[34%] rounded-full bg-white/15 blur-2xl" />
      <div className="absolute top-1/2 left-1/2 grid size-24 -translate-x-1/2 -translate-y-1/2 place-items-center rounded-3xl bg-white shadow-xl">
        <img src={logo} alt="" className="size-16 rounded-2xl" />
      </div>
      {ORBIT.map(({ icon: Icon, style }, i) => (
        <span key={i} style={style} className="absolute grid size-12 -translate-x-1/2 -translate-y-1/2 place-items-center rounded-2xl bg-white/15 shadow-lg ring-1 ring-white/30 backdrop-blur">
          <Icon className="size-5" />
        </span>
      ))}
    </div>
  )
}

function BrandPanel() {
  return (
    <div className="relative hidden overflow-hidden bg-brand-gradient p-12 text-white lg:flex lg:flex-col">
      {/* hoạ tiết nền */}
      <div className="pointer-events-none absolute -top-32 -right-24 size-[28rem] rounded-full bg-white/10 blur-2xl" />
      <div className="pointer-events-none absolute -bottom-40 -left-20 size-[26rem] rounded-full bg-black/10 blur-2xl" />
      <svg className="pointer-events-none absolute inset-0 h-full w-full opacity-[0.08]" aria-hidden>
        <defs>
          <pattern id="dots" width="22" height="22" patternUnits="userSpaceOnUse">
            <circle cx="2" cy="2" r="1.4" fill="#fff" />
          </pattern>
        </defs>
        <rect width="100%" height="100%" fill="url(#dots)" />
      </svg>

      <Brand inverted className="relative" />
      <div className="relative flex flex-1 items-center justify-center py-10">
        <ChannelOrbit />
      </div>
      <p className="relative text-xs text-white/60">© {new Date().getFullYear()} Star Telecom Co., Ltd (Unitel)</p>
    </div>
  )
}

export default function LoginPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const token = useAuthStore((s) => s.accessToken)
  const login = useLogin()
  const vsa = useVsaConfig()
  const [username, setUsername] = React.useState('')
  const [password, setPassword] = React.useState('')
  const [show, setShow] = React.useState(false)
  const redirect = params.get('redirect') || '/'

  if (token && !login.isPending) return <Navigate to={redirect} replace />

  const submit = (e: React.FormEvent) => {
    e.preventDefault()
    if (!username.trim() || !password) return
    login.mutate({ username: username.trim(), password }, { onSuccess: () => navigate(redirect, { replace: true }) })
  }

  return (
    <div className="grid min-h-screen lg:grid-cols-[minmax(0,1.05fr)_minmax(0,1fr)]">
      <BrandPanel />
      <div className="relative flex flex-col bg-background px-6 py-8 sm:px-12">
        <div className="flex items-center justify-between">
          <div className="lg:invisible">
            <Brand />
          </div>
          <LangSwitch />
        </div>
        <div className="mx-auto flex w-full max-w-[400px] flex-1 flex-col justify-center py-12">
          <h2 className="text-[28px] font-semibold tracking-tight">{t('login.title')}</h2>
          <p className="mt-2 text-sm text-muted-foreground">{t('login.subtitle')}</p>

          <form onSubmit={submit} className="mt-8 grid gap-4">
            <div className="grid gap-1.5">
              <Label htmlFor="username">{t('login.username')}</Label>
              <div className="relative">
                <User className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" />
                <Input id="username" autoComplete="username" autoFocus className="h-11 pl-9" value={username} onChange={(e) => setUsername(e.target.value)} placeholder={t('login.usernamePh')} />
              </div>
            </div>
            <div className="grid gap-1.5">
              <Label htmlFor="password">{t('login.password')}</Label>
              <div className="relative">
                <Lock className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" />
                <Input id="password" type={show ? 'text' : 'password'} autoComplete="current-password" className="h-11 pr-10 pl-9" value={password} onChange={(e) => setPassword(e.target.value)} placeholder="••••••••" />
                <button type="button" onClick={() => setShow((s) => !s)} aria-label={t('login.togglePw')} className="absolute top-1/2 right-2 grid size-7 -translate-y-1/2 cursor-pointer place-items-center rounded-md text-muted-foreground hover:bg-muted">
                  {show ? <EyeOff className="size-4" /> : <Eye className="size-4" />}
                </button>
              </div>
            </div>
            {login.isError && (
              <p role="alert" className="rounded-lg border border-danger/20 bg-danger-soft px-3 py-2.5 text-sm text-danger">
                {errorMessage(login.error)}
              </p>
            )}
            <Button type="submit" size="lg" className="mt-2 w-full" loading={login.isPending} disabled={!username.trim() || !password}>
              {t('login.submit')}
            </Button>
          </form>

          <div className="my-6 flex items-center gap-3 text-xs text-muted-foreground">
            <span className="h-px flex-1 bg-border" />
            {t('login.or')}
            <span className="h-px flex-1 bg-border" />
          </div>
          <Tooltip content={vsa.data?.enabled ? null : t('login.vsaNotConfigured')}>
            <span>
              <Button
                variant="outline"
                size="lg"
                className="w-full"
                disabled={!vsa.data?.enabled || !vsa.data.loginUrl}
                onClick={() => vsa.data?.loginUrl && location.assign(vsa.data.loginUrl)}
              >
                <ShieldCheck className="text-brand-600" />
                {t('login.vsa')}
              </Button>
            </span>
          </Tooltip>
        </div>
      </div>
    </div>
  )
}

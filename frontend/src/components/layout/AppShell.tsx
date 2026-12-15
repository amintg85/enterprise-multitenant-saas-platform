import { useQuery } from '@tanstack/react-query'
import {
  BarChart3,
  Bell,
  Building2,
  Check,
  ChevronsUpDown,
  CreditCard,
  FileText,
  Gauge,
  LayoutDashboard,
  LogOut,
  Moon,
  Repeat,
  ScrollText,
  Search,
  Settings,
  ShieldCheck,
  Sun,
  Users,
  UsersRound,
} from 'lucide-react'
import { useTheme } from 'next-themes'
import { useEffect, useState, type ReactNode } from 'react'
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router'
import { toast } from 'sonner'
import { Avatar, AvatarFallback } from '@/components/ui/avatar'
import { Button } from '@/components/ui/button'
import {
  Command,
  CommandDialog,
  CommandEmpty,
  CommandGroup,
  CommandInput,
  CommandItem,
  CommandList,
} from '@/components/ui/command'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import {
  Sidebar,
  SidebarContent,
  SidebarFooter,
  SidebarGroup,
  SidebarGroupLabel,
  SidebarHeader,
  SidebarInset,
  SidebarMenu,
  SidebarMenuButton,
  SidebarMenuItem,
  SidebarProvider,
  SidebarRail,
  SidebarTrigger,
  useSidebar,
} from '@/components/ui/sidebar'
import { Separator } from '@/components/ui/separator'
import { api, errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { initials, money } from '@/lib/format'
import { useDebounced } from '@/lib/hooks'
import type { Customer, Page, Permission } from '@/lib/types'
import { NotificationBell } from './NotificationBell'
import { StatusBanners } from './StatusBanners'

interface NavItem {
  to: string
  label: string
  icon: ReactNode
  permission?: Permission
}

const WORKSPACE: NavItem[] = [
  { to: '/', label: 'Dashboard', icon: <LayoutDashboard />, permission: 'ANALYTICS_READ' },
  { to: '/customers', label: 'Customers', icon: <Users />, permission: 'CUSTOMERS_READ' },
  { to: '/subscriptions', label: 'Subscriptions', icon: <Repeat />, permission: 'CUSTOMERS_READ' },
  { to: '/invoices', label: 'Invoices', icon: <FileText />, permission: 'INVOICES_READ' },
  { to: '/analytics', label: 'Analytics', icon: <BarChart3 />, permission: 'ANALYTICS_READ' },
]

const ORGANIZATION: NavItem[] = [
  { to: '/team', label: 'Team', icon: <UsersRound />, permission: 'MEMBERS_READ' },
  { to: '/billing', label: 'Billing & plan', icon: <CreditCard />, permission: 'BILLING_READ' },
  { to: '/audit', label: 'Audit log', icon: <ScrollText />, permission: 'AUDIT_READ' },
  { to: '/settings', label: 'Settings', icon: <Settings /> },
]

const PLATFORM: NavItem[] = [
  { to: '/admin', label: 'Platform overview', icon: <Gauge /> },
  { to: '/admin/tenants', label: 'Tenants', icon: <Building2 /> },
  { to: '/admin/audit', label: 'Platform audit', icon: <ShieldCheck /> },
]

function NavGroup({ label, items }: { label: string; items: NavItem[] }) {
  const { can } = useAuth()
  const { pathname } = useLocation()
  const { setOpenMobile } = useSidebar()
  const visible = items.filter((i) => !i.permission || can(i.permission))
  if (visible.length === 0) return null
  return (
    <SidebarGroup>
      <SidebarGroupLabel>{label}</SidebarGroupLabel>
      <SidebarMenu>
        {visible.map((item) => {
          const active = item.to === '/' || item.to === '/admin' ? pathname === item.to : pathname.startsWith(item.to)
          return (
            <SidebarMenuItem key={item.to}>
              <SidebarMenuButton asChild isActive={active} tooltip={item.label}>
                <NavLink to={item.to} onClick={() => setOpenMobile(false)} end={item.to === '/' || item.to === '/admin'}>
                  {item.icon}
                  <span>{item.label}</span>
                </NavLink>
              </SidebarMenuButton>
            </SidebarMenuItem>
          )
        })}
      </SidebarMenu>
    </SidebarGroup>
  )
}

function OrganizationSwitcher() {
  const { session, switchOrganization } = useAuth()
  const navigate = useNavigate()
  const org = session?.organization
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <SidebarMenuButton size="lg" className="data-[state=open]:bg-sidebar-accent" aria-label="Switch organization">
          <div className="flex aspect-square size-8 items-center justify-center rounded-lg bg-sidebar-primary text-sm font-semibold text-sidebar-primary-foreground">
            {org ? initials(org.name) : 'N'}
          </div>
          <div className="grid flex-1 text-left text-sm leading-tight">
            <span className="truncate font-semibold">{org?.name ?? 'Nimbus platform'}</span>
            <span className="truncate text-xs text-muted-foreground">{org ? `${org.planName} plan · ${session?.role?.toLowerCase()}` : 'Super admin'}</span>
          </div>
          <ChevronsUpDown className="ml-auto" aria-hidden />
        </SidebarMenuButton>
      </DropdownMenuTrigger>
      <DropdownMenuContent className="w-64" align="start">
        <DropdownMenuLabel className="text-xs text-muted-foreground">Organizations</DropdownMenuLabel>
        {session?.memberships.map((m) => (
          <DropdownMenuItem
            key={m.organizationId}
            onSelect={async () => {
              if (m.organizationId === org?.id) return
              try {
                await switchOrganization(m.organizationId)
                navigate('/')
                toast.success(`Switched to ${m.organizationName}`)
              } catch (e) {
                toast.error(errorMessage(e))
              }
            }}
          >
            <span className="flex size-6 items-center justify-center rounded border text-[10px] font-semibold">{initials(m.organizationName)}</span>
            <span className="flex-1 truncate">{m.organizationName}</span>
            {m.organizationId === org?.id ? <Check className="size-4" aria-label="Current" /> : <span className="text-xs text-muted-foreground">{m.role.toLowerCase()}</span>}
          </DropdownMenuItem>
        ))}
        {session?.memberships.length === 0 ? <DropdownMenuItem disabled>No organizations</DropdownMenuItem> : null}
      </DropdownMenuContent>
    </DropdownMenu>
  )
}

function ThemeToggle() {
  const { resolvedTheme, setTheme } = useTheme()
  const dark = resolvedTheme === 'dark'
  return (
    <Button variant="ghost" size="icon" onClick={() => setTheme(dark ? 'light' : 'dark')} aria-label={dark ? 'Switch to light theme' : 'Switch to dark theme'}>
      {dark ? <Sun aria-hidden /> : <Moon aria-hidden />}
    </Button>
  )
}

function UserMenu() {
  const { session, logout } = useAuth()
  const navigate = useNavigate()
  if (!session) return null
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" className="h-9 gap-2 px-2" aria-label="Account menu">
          <Avatar className="size-7">
            <AvatarFallback className="text-xs">{initials(session.user.fullName)}</AvatarFallback>
          </Avatar>
          <span className="hidden max-w-36 truncate text-sm md:inline">{session.user.fullName}</span>
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-56">
        <DropdownMenuLabel>
          <div className="truncate">{session.user.fullName}</div>
          <div className="truncate text-xs font-normal text-muted-foreground">{session.user.email}</div>
        </DropdownMenuLabel>
        <DropdownMenuSeparator />
        {session.organization ? (
          <DropdownMenuItem onSelect={() => navigate('/settings')}>
            <Settings aria-hidden /> Settings
          </DropdownMenuItem>
        ) : null}
        {session.user.superAdmin ? (
          <DropdownMenuItem onSelect={() => navigate('/admin')}>
            <ShieldCheck aria-hidden /> Platform console
          </DropdownMenuItem>
        ) : null}
        <DropdownMenuSeparator />
        <DropdownMenuItem
          onSelect={async () => {
            await logout()
            navigate('/login')
          }}
        >
          <LogOut aria-hidden /> Sign out
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}

/** ⌘K / Ctrl+K customer search. */
function CustomerSearch() {
  const { can } = useAuth()
  const navigate = useNavigate()
  const [open, setOpen] = useState(false)
  const [q, setQ] = useState('')
  const term = useDebounced(q, 200)
  const allowed = can('CUSTOMERS_READ')

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key.toLowerCase() === 'k' && (e.metaKey || e.ctrlKey)) {
        e.preventDefault()
        setOpen((o) => !o)
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  const results = useQuery({
    queryKey: ['customer-search', term],
    queryFn: () => api<Page<Customer>>('/api/customers', { query: { q: term, size: 8 } }),
    enabled: open && allowed && term.trim().length > 0,
  })

  if (!allowed) return null
  return (
    <>
      <Button variant="outline" className="h-9 w-full max-w-72 justify-start gap-2 text-muted-foreground" onClick={() => setOpen(true)}>
        <Search aria-hidden />
        <span className="truncate">Search customers…</span>
        <kbd className="ml-auto hidden rounded border bg-muted px-1.5 text-[10px] font-medium sm:inline">⌘K</kbd>
      </Button>
      <CommandDialog open={open} onOpenChange={setOpen} title="Search customers" description="Find a customer by name, email or company">
        {/* Results are already filtered by the API. */}
        <Command shouldFilter={false}>
          <CommandInput placeholder="Name, email or company…" value={q} onValueChange={setQ} />
          <CommandList>
            <CommandEmpty>{term ? (results.isFetching ? 'Searching…' : 'No customers found.') : 'Start typing to search.'}</CommandEmpty>
            {results.data && results.data.items.length > 0 ? (
              <CommandGroup heading="Customers">
                {results.data.items.map((c) => (
                  <CommandItem
                    key={c.id}
                    value={`${c.name} ${c.email} ${c.company ?? ''}`}
                    onSelect={() => {
                      setOpen(false)
                      setQ('')
                      navigate(`/customers/${c.id}`)
                    }}
                  >
                    <div className="flex min-w-0 flex-1 flex-col">
                      <span className="truncate">{c.name}</span>
                      <span className="truncate text-xs text-muted-foreground">{c.company ?? c.email}</span>
                    </div>
                    <span className="text-xs text-muted-foreground tabular">{money(c.mrrCents)}/mo</span>
                  </CommandItem>
                ))}
              </CommandGroup>
            ) : null}
          </CommandList>
        </Command>
      </CommandDialog>
    </>
  )
}

export function AppShell() {
  const { session } = useAuth()
  const hasOrg = Boolean(session?.organization)
  return (
    <SidebarProvider>
      <a href="#main" className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-50 focus:rounded focus:bg-background focus:px-3 focus:py-2">
        Skip to content
      </a>
      <Sidebar collapsible="icon">
        <SidebarHeader>
          <SidebarMenu>
            <SidebarMenuItem>
              <OrganizationSwitcher />
            </SidebarMenuItem>
          </SidebarMenu>
        </SidebarHeader>
        <SidebarContent>
          {hasOrg ? <NavGroup label="Workspace" items={WORKSPACE} /> : null}
          {hasOrg ? <NavGroup label="Organization" items={ORGANIZATION} /> : null}
          {session?.user.superAdmin ? <NavGroup label="Platform" items={PLATFORM} /> : null}
        </SidebarContent>
        <SidebarFooter>
          <Link to="/" className="flex items-center gap-2 px-2 py-1.5 text-xs text-muted-foreground group-data-[collapsible=icon]:hidden">
            <span className="flex size-5 items-center justify-center rounded bg-primary text-[10px] font-bold text-primary-foreground">N</span>
            Nimbus · Revenue operations
          </Link>
        </SidebarFooter>
        <SidebarRail />
      </Sidebar>
      <SidebarInset>
        <header className="sticky top-0 z-20 flex h-14 items-center gap-2 border-b bg-background/85 px-3 backdrop-blur sm:px-4">
          <SidebarTrigger aria-label="Toggle sidebar" />
          <Separator orientation="vertical" className="mr-1 h-5 data-vertical:self-center" />
          <div className="flex flex-1 items-center">{hasOrg ? <CustomerSearch /> : null}</div>
          <div className="flex items-center gap-1">
            {hasOrg ? <NotificationBell /> : <Bell className="hidden" aria-hidden />}
            <ThemeToggle />
            <UserMenu />
          </div>
        </header>
        <StatusBanners />
        <main id="main" className="mx-auto w-full max-w-7xl flex-1 space-y-6 p-4 sm:p-6">
          <Outlet />
        </main>
      </SidebarInset>
    </SidebarProvider>
  )
}

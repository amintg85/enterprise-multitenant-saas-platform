import { AuditLog } from '@/components/common/AuditLog'
import { PageHeader } from '@/components/common/PageHeader'
import { useAuth } from '@/lib/auth'

export default function AuditPage() {
  const { session } = useAuth()
  return (
    <div className="space-y-6">
      <PageHeader title="Audit log" description="Every sign-in, permission change and data change in this organization. Entries can't be edited or deleted." />
      <AuditLog endpoint="/api/audit" queryKey={['audit', session?.organization?.id]} />
    </div>
  )
}

import { X } from 'lucide-react'
import { AuditLog } from '@/components/common/AuditLog'
import { PageHeader } from '@/components/common/PageHeader'
import { Button } from '@/components/ui/button'
import { useTableParams } from '@/lib/hooks'

export default function PlatformAuditPage() {
  const t = useTableParams()
  const organizationId = t.get('organizationId')
  return (
    <div className="space-y-6">
      <PageHeader
        title="Platform audit"
        description="Audit events across all tenants, including platform actions such as suspensions."
        actions={
          organizationId ? (
            <Button variant="secondary" size="sm" onClick={() => t.set({ organizationId: '' })}>
              One tenant only <X aria-label="Show all tenants" />
            </Button>
          ) : null
        }
      />
      <AuditLog
        endpoint="/api/admin/audit"
        queryKey={['admin', 'audit']}
        extraQuery={organizationId ? { organizationId } : {}}
        showOrganization={!organizationId}
      />
    </div>
  )
}

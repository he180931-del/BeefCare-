import { Link, useNavigate } from 'react-router-dom'
import { activateTableRow, activateTableRowByKey, interactiveRowClass, Table, Td, Th } from '../../../shared/ui'
import { formatDayTime } from '../domain/format'
import { categoryLabel, shortFarmName } from '../domain/ticketRules'
import type { Ticket } from '../types'
import { TicketStatusBadge } from './TicketStatusBadge'

export function TicketTable({ items }: { items: Ticket[] }) {
  const navigate = useNavigate()
  return (
    <Table variant="panel">
      <thead>
        <tr>
          <Th>Mã</Th>
          <Th>Tiêu đề</Th>
          <Th>Danh mục</Th>
          <Th>Trang trại</Th>
          <Th>Trạng thái</Th>
          <Th>Cập nhật</Th>
        </tr>
      </thead>
      <tbody>
        {items.map((t) => (
          <tr
            key={t.id}
            tabIndex={0}
            onClick={(event) => activateTableRow(event, () => navigate(`/ho-tro/${t.id}`))}
            onKeyDown={(event) => activateTableRowByKey(event, () => navigate(`/ho-tro/${t.id}`))}
            className={interactiveRowClass}
          >
            <Td className="whitespace-nowrap font-medium">
              <Link to={`/ho-tro/${t.id}`} onClick={(e) => e.stopPropagation()} className="text-ink hover:underline focus-visible:outline-2 focus-visible:outline-brand">
                {t.code}
              </Link>
            </Td>
            <Td>
              <span className="block max-w-[280px] truncate" title={t.subject}>{t.subject}</span>
            </Td>
            <Td>{categoryLabel(t.category)}</Td>
            <Td>{shortFarmName(t.farmName)}</Td>
            <Td>
              <TicketStatusBadge ticket={t} variant="list" />
            </Td>
            <Td>{formatDayTime(t.updatedAt)}</Td>
          </tr>
        ))}
      </tbody>
    </Table>
  )
}

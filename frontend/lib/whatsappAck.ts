/**
 * WhatsApp delivery receipts as WAHA reports them (0 pending, 1 server, 2 device, 3 read, -1 error).
 *
 * Shared so the queue and a member request describe the same receipt with the same words.
 */
export interface AckLabel {
  key: string;
  style: string;
}

const LABELS: AckLabel[] = [
  { key: 'whatsapp.ack_error', style: 'text-red-600' },
  { key: 'whatsapp.ack_pending', style: 'text-amber-600' },
  { key: 'whatsapp.ack_server', style: 'text-gray-400' },
  { key: 'whatsapp.ack_device', style: 'text-emerald-600' },
  { key: 'whatsapp.ack_read', style: 'text-emerald-700 font-semibold' },
];

/** Label + colour for a receipt value, or null when no receipt has arrived. */
export function ackLabel(ack?: number | null): AckLabel | null {
  if (ack === null || ack === undefined) return null;
  if (ack < 0) return LABELS[0];
  return LABELS[Math.min(ack, 3) + 1];
}

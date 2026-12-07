/** 支付订单状态 */
export type PaymentOrderStatus = 'PENDING' | 'PAID' | 'CANCELLED'

/** 套餐支付订单，与后端 PaymentOrderResponse 一致 */
export interface PaymentOrder {
  id: number
  orderNo: string
  planId: number
  planName: string
  amount: number
  paymentMethod: string
  status: PaymentOrderStatus
  cashierUrl: string | null
  transactionId: string | null
  paidAt: string | null
  createdAt: string
}

export const PAYMENT_STATUS_LABELS: Record<PaymentOrderStatus, string> = {
  PENDING: '待支付',
  PAID: '已支付',
  CANCELLED: '已取消',
}

/** 支付方式中文标签 */
export const PAYMENT_METHOD_LABELS: Record<string, string> = {
  SANDBOX: '沙箱网关',
  ALIPAY: '支付宝',
}

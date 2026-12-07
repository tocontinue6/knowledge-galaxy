import { http } from '@/request/http'
import type { PageResult } from '@/types/api'
import type { PaymentOrder } from '@/types/payment'

/** 创建套餐支付订单：0 元套餐后端会直接开通 */
export function createPaymentOrder(
  planId: number,
  paymentMethod: 'SANDBOX' | 'ALIPAY' = 'SANDBOX',
): Promise<PaymentOrder> {
  return http.post<PaymentOrder>('/v1/payment/orders', {
    planId,
    paymentMethod,
  })
}

/** 我的支付订单 */
export function fetchMyPaymentOrders(query: {
  pageNum: number
  pageSize: number
}): Promise<PageResult<PaymentOrder>> {
  return http.get<PageResult<PaymentOrder>>('/v1/payment/orders', query)
}

/** 订单详情，收银台使用 */
export function fetchPaymentOrder(orderNo: string): Promise<PaymentOrder> {
  return http.get<PaymentOrder>(`/v1/payment/orders/${orderNo}`)
}

/** 沙箱支付确认：接入真实网关后由异步回调替代 */
export function payPaymentOrder(orderNo: string): Promise<PaymentOrder> {
  return http.post<PaymentOrder>(`/v1/payment/orders/${orderNo}/pay`)
}

/** 取消未支付订单 */
export function cancelPaymentOrder(orderNo: string): Promise<PaymentOrder> {
  return http.post<PaymentOrder>(`/v1/payment/orders/${orderNo}/cancel`)
}

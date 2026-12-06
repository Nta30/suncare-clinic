import Notification from '../../components/ui/Notification'
import { useState } from 'react'
import { invoiceMoney } from './invoicePresentation'
import { showToast } from '../../services/toast'
import styles from './InvoiceDetail.module.css'

export default function SepayPayment({ payment }) {
  const [failedUrl, setFailedUrl] = useState(null)
  if (!payment || payment.status === 'DISABLED') return null
  const ready = payment.status === 'READY'
  async function copyReference() {
    try {
      await navigator.clipboard.writeText(payment.reference)
      showToast('Đã sao chép nội dung chuyển khoản.', 'success')
    } catch {
      showToast('Không thể sao chép tự động. Vui lòng chọn và sao chép mã bên trên.', 'error')
    }
  }
  return <section className={styles.payment} aria-label='Chuyển khoản VietQR'>
    <h3>Thanh toán chuyển khoản <small>VietQR · SePay</small></h3>
    {payment.mode === 'TEST' && <p className={styles.testNotice}>THỬ NGHIỆM — Không chuyển tiền thật.</p>}
    {payment.awaitingLabRoom > 0 && <Notification as='p' type='warning' inline role='status' className='text-clinical-warning'>Có {payment.awaitingLabRoom} chỉ định đã trả đủ nhưng chưa có phòng LAB phù hợp. Giữ READY; vui lòng liên hệ LAB.</Notification>}
    {payment.status === 'PAID' ? <div className={styles.paidPanel}><strong>Đã thanh toán đủ.</strong><p>Giao dịch đã được hệ thống ghi nhận. Không sử dụng QR trên bản in cũ.</p></div> : ready ? <>
      <div className={styles.qrArea}>
        {payment.qrImageUrl && failedUrl !== payment.qrImageUrl && <img src={payment.qrImageUrl}
          width='200' height='200' alt='VietQR chuyển khoản thanh toán hóa đơn' referrerPolicy='no-referrer'
          onError={() => setFailedUrl(payment.qrImageUrl)} />}
        <div><small>Số tiền cần thanh toán</small><strong className={styles.qrAmount}>{invoiceMoney(payment.outstandingAmount)}</strong><small>Quét bằng ứng dụng ngân hàng</small></div>
      </div>
      {failedUrl === payment.qrImageUrl && <Notification as='p' type='error' inline role='alert'>Chưa tải được ảnh VietQR. Có thể thanh toán CASH tại quầy hoặc tải lại hóa đơn.</Notification>}
      <dl className={styles.bankDetails}>
        <div><dt>Ngân hàng</dt><dd>{payment.bankCode === 'MB' ? 'MB Bank' : payment.bankCode}</dd></div>
        <div><dt>Tài khoản nhận</dt><dd>{payment.accountNumber}</dd></div>
        <div><dt>Chủ tài khoản</dt><dd>{payment.accountName}</dd></div>
        <div><dt>Nội dung chuyển khoản</dt><dd>{payment.reference}</dd></div>
      </dl>
      <button type='button' className={styles.copyButton} onClick={copyReference}>Sao chép nội dung chuyển khoản</button>
      <p className={styles.paymentNote}>Giữ nguyên nội dung. Hệ thống tự ghi nhận sau khi nhận webhook hợp lệ; không cần thu ngân xác nhận.</p>
    </> : <p>{payment.status === 'NOT_PAYABLE' ? 'Hóa đơn không còn đủ điều kiện thanh toán.' : 'VietQR chưa sẵn sàng hoặc cấu hình đã thay đổi. Vui lòng liên hệ quầy thu ngân.'}</p>}
  </section>
}

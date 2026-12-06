import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faHeartPulse } from '@fortawesome/free-solid-svg-icons'
import styles from './InvoiceDetail.module.css'
import SepayPayment from './SepayPayment'
import { invoiceMoney, invoiceTime, invoicePaymentSummary, roomDescription } from './invoicePresentation'

export default function InvoiceContent({ detail, qrImage, qrError, qrExpired = false, allowMomo = true }) {
  const { invoice, patientCode, encounterCode, rooms } = detail
  const summary = invoicePaymentSummary(detail)
  const hasClinical = invoice.lines.some((line) => line.lineType === 'CLS')
  const useSepay = detail.sepay && detail.sepay.status !== 'DISABLED'
  return (
    <article className={styles.paper} aria-label={`Nội dung hóa đơn ${invoice.code}`} data-invoice-payment-state={summary.state}>
      <header className={styles.brandHeader}>
        <div className={styles.logo}>
          <span><FontAwesomeIcon icon={faHeartPulse} aria-hidden='true' /></span>
          <div><strong>SUNCARE CLINIC</strong><small>Phòng khám đa khoa</small></div>
        </div>
        <div className={styles.facility}>
          <h3>{invoice.facilityName || 'SUNCARE CLINIC'}</h3>
          {invoice.facilityAddress && <p>{invoice.facilityAddress}</p>}
        </div>
      </header>
      <section className={styles.documentHeading}>
        <div><h2 className={styles.title}>HÓA ĐƠN VIỆN PHÍ</h2><p>Chi tiết dịch vụ và tình trạng thanh toán</p></div>
        <span className={`${styles.status} ${styles[summary.state]}`} data-invoice-status>{summary.label}</span>
      </section>
      <div className={styles.metaGrid}>
        <section className={styles.metaCard} aria-label='Thông tin hóa đơn'>
          <h3>Thông tin hóa đơn</h3>
          <dl className={styles.metadata}>
            <div><dt>Mã hóa đơn</dt><dd className={styles.code}>{invoice.code}</dd></div>
            <div><dt>Ngày phát hành</dt><dd>{invoiceTime(invoice.issuedAt)}</dd></div>
            {encounterCode && <div><dt>Mã lượt khám</dt><dd className={styles.code}>{encounterCode}</dd></div>}
          </dl>
        </section>
        <section className={styles.metaCard} aria-label='Thông tin bệnh nhân'>
          <h3>Thông tin bệnh nhân</h3>
          <p className={styles.patientName}>{invoice.patientName}</p>
          <dl className={styles.metadata}>
            {patientCode && <div><dt>Mã bệnh nhân</dt><dd className={styles.code}>{patientCode}</dd></div>}
            <div><dt>Địa chỉ</dt><dd>{invoice.patientAddress || 'Chưa ghi nhận'}</dd></div>
          </dl>
        </section>
      </div>
      <div className={styles.tableViewport} role='region' aria-label='Chi tiết dịch vụ hóa đơn' tabIndex={0}>
        <table className={styles.services}>
          <thead><tr>
            <th className={styles.sequence} scope='col'>STT</th><th scope='col'>Tên dịch vụ</th>
            {hasClinical && <th scope='col'>Phòng thực hiện</th>}
            <th className={styles.quantity} scope='col'>SL</th>
            <th className={styles.amount} scope='col'>Đơn giá</th><th className={styles.amount} scope='col'>Thành tiền</th>
          </tr></thead>
          <tbody>{invoice.lines.map((line, index) => <tr key={line.id} data-invoice-service-line>
            <td className={styles.sequence}>{index + 1}</td>
            <td><strong className={styles.serviceName}>{line.serviceName}</strong>{line.status === 'CANCELLED' && <small className='block'>Đã hủy</small>}</td>
            {hasClinical && <td className={styles.room}>{roomDescription(line, rooms)}</td>}
            <td className={styles.quantity}>{line.quantity} {line.unitName}</td>
            <td className={styles.amount}>{invoiceMoney(line.unitPrice)}</td><td className={styles.amount}>{invoiceMoney(line.amount)}</td>
          </tr>)}</tbody>
        </table>
      </div>
      <p className={styles.tableHint}>Vuốt ngang bảng để xem đầy đủ dịch vụ và số tiền trên màn hình nhỏ.</p>
      <div className={styles.bottomGrid}>
        <section className={styles.noteCard} aria-label='Thông tin và lưu ý'>
          <h3>Thông tin và lưu ý</h3>
          <ul><li>Vui lòng kiểm tra thông tin hóa đơn trước khi thanh toán.</li><li>Giữ lại chứng từ để đối chiếu khi cần thiết.</li><li>Chỉ giao dịch được hệ thống xác minh mới được ghi nhận.</li><li>Không sử dụng QR bản in cũ sau khi số dư thay đổi hoặc đã thanh toán đủ.</li></ul>
        </section>
        {useSepay ? <SepayPayment payment={detail.sepay} /> : <section className={styles.payment} aria-label='Thanh toán hóa đơn'>
          <h3>Thanh toán hóa đơn</h3>
          {summary.state === 'paid' ? <div className={styles.paidPanel}><strong>Đã thanh toán đủ.</strong><p>Không sử dụng QR cũ.</p></div> : <>
            <p>{allowMomo ? 'Thanh toán tiền mặt tại quầy hoặc MoMo qua QR trên hóa đơn.' : 'Thanh toán tiền mặt tại quầy thu ngân.'}</p>
            {allowMomo && qrImage && <div className={styles.qrArea}><img src={qrImage} width='200' height='200' alt='QR MoMo thanh toán hóa đơn' /><div><small>Còn phải thanh toán</small><strong className={styles.qrAmount}>{invoiceMoney(summary.due)}</strong><small>QR có hiệu lực đến: {invoiceTime(detail.payment?.expiresAt)}</small></div></div>}
            {allowMomo && !qrImage && <p>{qrError || (qrExpired || ['EXPIRED', 'STALE'].includes(detail.payment?.qrStatus) ? 'QR hết hạn hoặc số dư đã thay đổi. Liên hệ thu ngân đối soát trước khi cấp QR mới.' : 'QR chưa khả dụng. Vui lòng liên hệ quầy thu ngân.')}</p>}
          </>}
        </section>}
      </div>
      <section className={styles.totalSection} aria-label='Tổng kết thanh toán'>
        <dl className={styles.totalBox}>
          <div><dt>Tổng tiền dịch vụ</dt><dd data-invoice-total>{invoiceMoney(summary.total)}</dd></div>
          <div><dt>Đã thanh toán</dt><dd data-invoice-paid>{invoiceMoney(summary.paid)}</dd></div>
          <div className={styles.dueRow}><dt>Còn phải thanh toán</dt><dd data-invoice-due>{invoiceMoney(summary.due)}</dd></div>
          <div className={styles.grandRow}><dt>Tổng cộng</dt><dd>{invoiceMoney(summary.total)}</dd></div>
        </dl>
      </section>
      <footer className={styles.invoiceFooter}>
        <p>Hóa đơn được phát hành từ hệ thống Suncare Clinic. Vui lòng liên hệ phòng khám nếu cần hỗ trợ đối chiếu thông tin thanh toán.</p>
        <div className={styles.signature}><strong>ĐẠI DIỆN PHÒNG KHÁM</strong><span>(Ký, ghi rõ họ tên)</span></div>
      </footer>
    </article>
  )
}

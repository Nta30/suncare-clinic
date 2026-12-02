export function completionChecks({ encounterId, clinical, billing, prescriptions, orders, results, blockers = [] }) {
  const row = (name, status, detail) => ({ name, status, detail })
  const diagnosis = clinical ? row('Chẩn đoán xác định', clinical.diagnoses.some((item) => item.diagnosisType === 'FINAL') ? 'pass' : 'fail',
    clinical.diagnoses.some((item) => item.diagnosisType === 'FINAL') ? 'Đã lưu chẩn đoán FINAL.' : 'Chưa có chẩn đoán FINAL được lưu.') : row('Chẩn đoán xác định', 'warning', 'Chưa đọc được dữ liệu chẩn đoán.')
  let payment = row('Phí khám', 'warning', 'Chưa đọc được dữ liệu thanh toán.')
  let cls = row('Chỉ định cận lâm sàng', 'warning', 'Chưa đọc được dữ liệu chỉ định liên quan hóa đơn.')
  if (billing) {
    const documents = billing.invoices.filter(({ invoice }) => invoice.status !== 'VOID')
    const fee = documents.some(({ invoice }) => invoice.status === 'ISSUED' && invoice.lines.some((line) => line.lineType === 'EXAMINATION' && line.status === 'ACTIVE'))
    const settled = fee && documents.every(({ invoice, paymentStatus }) => invoice.status === 'ISSUED' && ['PAID', 'NOT_APPLICABLE'].includes(paymentStatus))
    payment = row('Phí khám', settled ? 'pass' : 'fail', settled ? 'Phí khám và các khoản phải thu đã thanh toán đầy đủ.' : 'Chưa phát hành phí khám, còn hóa đơn nháp hoặc chưa thanh toán đủ.')
  }
  if (orders) {
    const unfinished = orders.filter((item) => !['COMPLETED', 'CANCELLED'].includes(item.status)).length
    if (unfinished) cls = row('Chỉ định cận lâm sàng', 'fail', `${unfinished} chỉ định chưa hoàn thành. Cần hoàn tất hoặc hủy chỉ định theo nghiệp vụ.`)
    else if (!orders.length) cls = row('Chỉ định cận lâm sàng', 'pass', 'Không có chỉ định CLS.')
    else if (results) {
      const missing = orders.filter((order) => order.status !== 'CANCELLED' && !results.some((result) => result.orderId === order.id && result.current && result.review && result.review.encounterId === encounterId && result.review.resultVersionId === result.resultId)).length
      cls = missing ? row('Chỉ định cận lâm sàng', 'fail', `${missing} chỉ định chưa có kết quả phát hành hiện hành được review. Kiểm tra mục Cận lâm sàng.`)
        : row('Chỉ định cận lâm sàng', 'pass', 'Các chỉ định đã hủy hoặc đã hoàn tất và được review đúng bản kết quả hiện hành. Chờ hoàn tiền không chặn hoàn tất.')
    } else cls = row('Chỉ định cận lâm sàng', 'warning', 'Chưa đọc được kết quả và review hiện hành.')
  }
  let prescription = row('Đơn thuốc', 'warning', 'Chưa đọc được dữ liệu đơn thuốc.')
  if (prescriptions) {
    const ready = prescriptions.every((item) => item.status === 'ISSUED')
    prescription = row('Đơn thuốc', ready ? 'pass' : 'fail', ready ? prescriptions.length ? 'Đơn thuốc đã phát hành, không còn DRAFT.' : 'Không kê đơn thuốc.' : 'Còn đơn thuốc DRAFT; cần phát hành hoặc bỏ đơn nháp.')
  }
  return [diagnosis, payment, prescription, row('Dữ liệu khám', blockers.length ? 'fail' : 'pass', blockers.length ? blockers.join(' ') : 'Không còn thay đổi chưa lưu hoặc thao tác đang xử lý.'), cls]
}

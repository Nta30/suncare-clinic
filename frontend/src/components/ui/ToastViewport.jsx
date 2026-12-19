import { useSyncExternalStore } from 'react'
import { createPortal } from 'react-dom'
import { dismissToast, getToasts, subscribeToasts } from '../../services/toast'
import styles from './ToastViewport.module.css'

const labels = { success: 'Thành công', error: 'Có lỗi', warning: 'Lưu ý', info: 'Thông báo' }
const icons = { success: '✓', error: '!', warning: '!', info: 'i' }

export default function ToastViewport() {
  const items = useSyncExternalStore(subscribeToasts, getToasts)
  return createPortal(<div className={styles.viewport} aria-label='Thông báo ứng dụng'>
    {items.map((item) => <div key={item.id} className={`${styles.toast} ${styles[item.type] || styles.info} ${item.closing ? styles.leaving : ''}`}
      role={item.type === 'error' ? 'alert' : 'status'} aria-atomic='true'>
      <span className={styles.icon} aria-hidden='true'>{icons[item.type] || icons.info}</span>
      <div className={styles.content}><p className={styles.title}>{labels[item.type] || labels.info}</p><p>{item.message}</p></div>
      <button type='button' className={styles.close} onClick={() => dismissToast(item.id)} aria-label='Đóng thông báo'>×</button>
      <span className={styles.progress} aria-hidden='true' />
    </div>)}
  </div>, document.body)
}

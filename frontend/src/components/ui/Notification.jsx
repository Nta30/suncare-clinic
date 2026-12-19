import { Children, isValidElement, useEffect } from 'react'
import { showToast } from '../../services/toast'

function textContent(children) {
  return Children.toArray(children).map((child) => {
    if (typeof child === 'string' || typeof child === 'number') return String(child)
    if (!isValidElement(child) || child.type === 'button' || child.props.onClick || child.type?.name === 'Button') return ''
    return textContent(child.props.children)
  }).join(' ').replace(/\s+/g, ' ').trim()
}

// Keep recovery actions and important errors in the page after the toast closes.
export default function Notification({ as: Tag = 'p', type, inline = false, role, children, ...props }) {
  const message = textContent(children)
  const kind = type || (role === 'alert' ? 'error' : 'success')
  useEffect(() => { showToast(message, kind) }, [message, kind])
  return inline ? <Tag {...props}>{children}</Tag> : null
}

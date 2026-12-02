import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './index.css'
import App from './App.jsx'
import DemoPaymentScan from './features/appointment/DemoPaymentScan.jsx'

const scanParams = new URLSearchParams(window.location.hash.slice(1))
const cashierScanKey = scanParams.get('cashier-demo-scan')
const scanKey = cashierScanKey || scanParams.get('demo-scan')

createRoot(document.getElementById('root')).render(
  <StrictMode>
    {scanKey ? <DemoPaymentScan scanKey={scanKey} cashier={Boolean(cashierScanKey)} /> : <App />}
  </StrictMode>,
)

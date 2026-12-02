import { useEffect, useId, useRef, useState } from 'react'
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import { faVideo } from '@fortawesome/free-solid-svg-icons'
import Button from '../../components/ui/Button'
import { getToken } from '../../services/accountApi'
import { reportVideoParticipation, requestVideoToken } from '../../services/videoApi'

const states = {
  idle: 'Sẵn sàng vào phòng',
  connecting: 'Đang kết nối…',
  connected: 'Đã kết nối',
  reconnecting: 'Đang kết nối lại…',
  disconnected: 'Đã ngắt kết nối',
}

const emptyMedia = { localVideo: null, remoteVideo: null, remoteAudio: null, hasPeer: false, mic: false, camera: false, audioBlocked: false }

function closeParticipation(attempt) {
  if (!attempt?.closeParticipation) return
  attempt.closeParticipation()
  attempt.closeParticipation = null
}

function MediaTrack({ track, audio = false, local = false }) {
  const media = useRef(null)
  useEffect(() => {
    const element = media.current
    track.attach(element)
    return () => { track.detach(element) }
  }, [track])

  return audio ? <audio ref={media} autoPlay /> : (
    <video ref={media} autoPlay playsInline muted={local} className='h-full w-full object-contain' aria-label={local ? 'Camera của bạn' : 'Camera người cùng phòng'} />
  )
}

export default function OnlineVideoRoom({ appointmentId, onSessionExpired }) {
  const titleId = useId()
  const connection = useRef(null)
  const historyQueue = useRef(Promise.resolve())
  const [status, setStatus] = useState('idle')
  const [error, setError] = useState('')
  const [media, setMedia] = useState(emptyMedia)
  const [deviceBusy, setDeviceBusy] = useState(false)
  const [leaving, setLeaving] = useState(false)

  useEffect(() => {
    function pageHide() {
      const current = connection.current
      connection.current = null
      current?.abort.abort()
      closeParticipation(current)
      void current?.room?.disconnect().catch(() => {})
    }
    function pageShow(event) {
      if (!event.persisted) return
      setStatus('disconnected')
      setMedia(emptyMedia)
      setDeviceBusy(false)
    }
    window.addEventListener('pagehide', pageHide)
    window.addEventListener('pageshow', pageShow)
    return () => {
      window.removeEventListener('pagehide', pageHide)
      window.removeEventListener('pageshow', pageShow)
      pageHide()
    }
  }, [])

  function openParticipation(attempt) {
    if (attempt.closeParticipation) return
    const connectionId = crypto.randomUUID()
    function report(joined) {
      historyQueue.current = historyQueue.current
        .then(() => reportVideoParticipation(appointmentId, connectionId, joined, attempt.accessToken))
        .catch((failure) => {
          if (connection.current === attempt) setError(failure.message)
        })
    }
    attempt.closeParticipation = () => report(false)
    report(true)
  }

  async function join() {
    if (connection.current) return
    const attempt = { abort: new AbortController(), accessToken: getToken() }
    connection.current = attempt
    setStatus('connecting')
    setError('')
    let receivingToken = true
    try {
      const { url, token } = await requestVideoToken(appointmentId, attempt.abort.signal)
      receivingToken = false
      const { Room, RoomEvent, Track } = await import('livekit-client')
      if (connection.current !== attempt) return
      const room = new Room({ adaptiveStream: true, dynacast: true })
      attempt.room = room

      function updateMedia() {
        if (connection.current !== attempt) return
        const peer = room.remoteParticipants.values().next().value
        const local = room.localParticipant
        function activeTrack(participant, source) {
          const publication = participant?.getTrackPublication(source)
          return publication && !publication.isMuted ? publication.track : null
        }
        setMedia({
          localVideo: activeTrack(local, Track.Source.Camera),
          remoteVideo: activeTrack(peer, Track.Source.Camera),
          remoteAudio: activeTrack(peer, Track.Source.Microphone),
          hasPeer: Boolean(peer),
          mic: local.isMicrophoneEnabled,
          camera: local.isCameraEnabled,
          audioBlocked: !room.canPlaybackAudio,
        })
      }

      for (const event of [RoomEvent.TrackSubscribed, RoomEvent.TrackUnsubscribed, RoomEvent.TrackMuted,
        RoomEvent.TrackUnmuted, RoomEvent.LocalTrackPublished, RoomEvent.LocalTrackUnpublished,
        RoomEvent.ParticipantConnected, RoomEvent.ParticipantDisconnected, RoomEvent.AudioPlaybackStatusChanged]) {
        room.on(event, updateMedia)
      }
      function reconnecting() {
        if (connection.current !== attempt) return
        closeParticipation(attempt)
        setStatus('reconnecting')
      }
      room.on(RoomEvent.SignalReconnecting, reconnecting)
      room.on(RoomEvent.Reconnecting, reconnecting)
      room.on(RoomEvent.Reconnected, () => {
        if (connection.current !== attempt) return
        setStatus('connected')
        openParticipation(attempt)
        updateMedia()
      })
      room.on(RoomEvent.Disconnected, () => {
        if (connection.current !== attempt || !attempt.connected) return
        closeParticipation(attempt)
        connection.current = null
        setStatus('disconnected')
        setMedia(emptyMedia)
        setDeviceBusy(false)
      })

      await room.connect(url, token, { maxRetries: 1, websocketTimeout: 10000, peerConnectionTimeout: 10000 })
      if (connection.current !== attempt) {
        await room.disconnect()
        return
      }
      attempt.connected = true
      setStatus('connected')
      openParticipation(attempt)
      updateMedia()
    } catch (failure) {
      if (connection.current !== attempt) return
      connection.current = null
      setStatus('disconnected')
      setMedia(emptyMedia)
      void attempt.room?.disconnect().catch(() => {})
      if (failure.status === 401) onSessionExpired(failure.message)
      else setError(receivingToken ? failure.message : 'Không thể kết nối phòng video. Hãy kiểm tra mạng và thử lại.')
    }
  }

  async function leave() {
    const current = connection.current
    if (!current) return
    connection.current = null
    current.abort.abort()
    closeParticipation(current)
    setLeaving(true)
    setStatus('disconnected')
    setMedia(emptyMedia)
    setDeviceBusy(false)
    setError('')
    try {
      await current.room?.disconnect()
    } catch {
      setError('Không thể đóng kết nối video sạch. Hãy tải lại trang.')
    } finally {
      setLeaving(false)
    }
  }

  async function toggleDevice(device) {
    const current = connection.current
    if (!current?.room || deviceBusy) return
    const participant = current.room.localParticipant
    setDeviceBusy(true)
    setError('')
    try {
      if (device === 'mic') await participant.setMicrophoneEnabled(!participant.isMicrophoneEnabled)
      else await participant.setCameraEnabled(!participant.isCameraEnabled)
    } catch {
      if (connection.current === current) setError(device === 'mic'
        ? 'Không thể dùng mic. Hãy kiểm tra thiết bị và quyền truy cập của trình duyệt.'
        : 'Không thể dùng camera. Hãy kiểm tra thiết bị và quyền truy cập của trình duyệt.')
    } finally {
      if (connection.current === current) {
        setMedia((previous) => ({ ...previous, mic: participant.isMicrophoneEnabled, camera: participant.isCameraEnabled }))
        setDeviceBusy(false)
      }
    }
  }

  async function startAudio() {
    const current = connection.current
    try {
      await current?.room?.startAudio()
    } catch {
      if (connection.current === current) setError('Không thể phát âm thanh. Hãy kiểm tra đầu ra âm thanh.')
    }
  }

  const inRoom = status === 'connected' || status === 'reconnecting'
  return (
    <section aria-labelledby={titleId} className='min-w-0 space-y-3 rounded-2xl border border-clinical-border bg-white p-4 sm:p-5'>
      <div className='flex flex-wrap items-center justify-between gap-2 border-b border-clinical-border pb-3'>
        <h2 id={titleId} className='flex items-center gap-2 text-lg font-bold'>
          <FontAwesomeIcon icon={faVideo} className='text-clinical-leaf' /> Phòng khám video
        </h2>
        <p role='status' className={`rounded-full px-3 py-1 text-xs font-semibold ${status === 'connected' ? 'bg-clinical-leaf-soft text-clinical-success' : 'bg-suncare-100 text-suncare-800'}`}>{states[status]}</p>
      </div>
      {status === 'idle' && <div className='rounded-xl bg-clinical-leaf-soft p-4'>
        <p className='font-semibold'>Chuẩn bị mic và camera</p>
        <p className='mt-1 text-sm leading-relaxed text-clinical-ink'>Sau khi vào phòng, dùng nút Bật mic và Bật camera. Cho phép trình duyệt dùng thiết bị nếu được hỏi.</p>
      </div>}
      {inRoom && (
        <div className='relative grid aspect-video max-h-[28rem] place-items-center overflow-hidden rounded-xl bg-clinical-ink text-white'>
          {media.remoteVideo
            ? <MediaTrack track={media.remoteVideo} />
            : <p className='px-4 text-center text-sm'>{media.hasPeer ? 'Người cùng phòng đã tắt camera.' : 'Đang chờ người cùng phòng.'}</p>}
          {media.remoteAudio && <MediaTrack track={media.remoteAudio} audio />}
          {media.localVideo && <div className='absolute right-2 top-2 aspect-video w-1/4 overflow-hidden rounded-lg border border-white bg-clinical-ink'><MediaTrack track={media.localVideo} local /></div>}
        </div>
      )}
      <div className='flex flex-wrap gap-2 rounded-xl bg-clinical-canvas p-2'>
        {inRoom && <>
          <Button aria-pressed={media.mic} disabled={deviceBusy || status !== 'connected'} onClick={() => toggleDevice('mic')}>{media.mic ? 'Tắt mic' : 'Bật mic'}</Button>
          <Button aria-pressed={media.camera} disabled={deviceBusy || status !== 'connected'} onClick={() => toggleDevice('camera')}>{media.camera ? 'Tắt camera' : 'Bật camera'}</Button>
          {media.audioBlocked && <Button onClick={startAudio}>Bật âm thanh cuộc gọi</Button>}
        </>}
        {inRoom || status === 'connecting'
          ? <Button variant={inRoom ? 'danger' : 'outline'} onClick={leave}>{status === 'connecting' ? 'Hủy kết nối' : 'Rời phòng'}</Button>
          : <Button variant='primary' disabled={leaving} onClick={join}>{status === 'disconnected' ? 'Kết nối lại' : 'Vào phòng video'}</Button>}
      </div>
      {error && <p role='alert' className='text-sm font-semibold text-clinical-danger'>{error}</p>}
      <p className='text-sm text-clinical-muted'>Rời phòng hoặc mất kết nối video không tự hoàn tất lượt khám.</p>
    </section>
  )
}

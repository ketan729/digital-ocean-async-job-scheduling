import { useEffect, useState } from 'react'
import { api } from '../api/client'

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i

function isUuid(value) {
  return Boolean(value) && UUID_RE.test(value.trim())
}

export default function DefinitionView({ definitionId, runId, onDefinitionIdChange, onRunIdChange }) {
  const [defInput, setDefInput] = useState(definitionId || '')
  const [runInput, setRunInput] = useState(runId || '')
  const [definition, setDefinition] = useState(null)
  const [run, setRun] = useState(null)
  const [runs, setRuns] = useState([])
  const [logs, setLogs] = useState([])
  const [error, setError] = useState('')

  useEffect(() => { setDefInput(definitionId || '') }, [definitionId])
  useEffect(() => { setRunInput(runId || '') }, [runId])

  useEffect(() => {
    if (!definitionId && !runId) return undefined

    if ((definitionId && !isUuid(definitionId)) || (runId && !isUuid(runId))) {
      setError('IDs must be full UUIDs (do not paste truncated queue display values)')
      return undefined
    }

    let cancelled = false

    async function refresh() {
      try {
        setError('')
        if (definitionId) {
          const [d, rlist, l] = await Promise.all([
            api.getDefinition(definitionId),
            api.getDefinitionRuns(definitionId),
            api.getDefinitionLogs(definitionId, runId || undefined)
          ])
          if (cancelled) return
          setDefinition(d)
          setRuns(rlist)
          setLogs(l.logs || [])
        }
        if (runId) {
          const [r, rl] = await Promise.all([
            api.getRun(runId),
            api.getRunLogs(runId)
          ])
          if (cancelled) return
          setRun(r)
          if (!definitionId) {
            setLogs(rl.logs || [])
            onDefinitionIdChange?.(r.definitionId)
          }
        }
      } catch (err) {
        if (!cancelled) setError(err.message)
      }
    }

    refresh()
    const t = setInterval(refresh, 1500)
    return () => {
      cancelled = true
      clearInterval(t)
    }
  }, [definitionId, runId, onDefinitionIdChange])

  function load() {
    const def = defInput.trim()
    const run = runInput.trim()
    if (def && !isUuid(def)) {
      setError('Definition ID must be a full UUID')
      return
    }
    if (run && !isUuid(run)) {
      setError('Run ID must be a full UUID')
      return
    }
    onDefinitionIdChange?.(def)
    onRunIdChange?.(run)
  }

  return (
    <div className="stack">
      <div className="panel stack">
        <div className="grid">
          <label>Definition ID (job id)
            <input value={defInput} onChange={(e) => setDefInput(e.target.value)} placeholder="UUID from submit" />
          </label>
          <label>Run ID (optional)
            <input value={runInput} onChange={(e) => setRunInput(e.target.value)} placeholder="specific run" />
          </label>
        </div>
        <div className="actions">
          <button className="primary" type="button" onClick={load}>Load</button>
        </div>
        {error && <div className="msg error">{error}</div>}
      </div>

      {definition && (
        <div className="panel stack">
          <h3>Definition</h3>
          <div className="mono">
            {definition.name} · {definition.status} · {definition.priority} · {definition.scheduleType}
            <br />
            runs {definition.runCount}/{definition.maxRuns}
            {definition.nextFireAt ? ` · nextFire ${definition.nextFireAt}` : ''}
            {definition.scheduleEndAt ? ` · end ${definition.scheduleEndAt}` : ''}
          </div>
          <table>
            <thead>
              <tr>
                <th>Fire</th>
                <th>Run ID</th>
                <th>Status</th>
                <th>Started</th>
                <th>Ended</th>
                <th>Error</th>
              </tr>
            </thead>
            <tbody>
              {runs.map((r) => (
                <tr key={r.runId}>
                  <td>{r.fireIndex}</td>
                  <td>
                    <button className="ghost" type="button" onClick={() => onRunIdChange?.(r.runId)}>
                      <span className="mono">{r.runId}</span>
                    </button>
                  </td>
                  <td><span className={`badge ${statusClass(r.status)}`}>{r.status}</span></td>
                  <td className="mono">{r.startedAt || '-'}</td>
                  <td className="mono">{r.endedAt || '-'}</td>
                  <td>{r.currentError || '-'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {run && (
        <div className="panel stack">
          <h3>Run status</h3>
          <div className="mono">
            {run.jobId}
            <br />
            status={run.status} retries={run.retryCount}/{run.maxRetries} errors={run.errorCount}
            <br />
            worker={run.workerId || '-'} lockedBy={run.lockedBy || '-'}
            <br />
            started={run.startedAt || '-'} ended={run.endedAt || '-'}
            <br />
            nextRunnable={run.nextRunnableAt || '-'}
            {run.currentError ? <><br />error={run.currentError}</> : null}
          </div>
        </div>
      )}

      <div className="panel stack">
        <h3>Logs</h3>
        <div className="logs">
          {logs.length === 0 && <div className="log-line">No logs yet</div>}
          {logs.map((l) => (
            <div key={`${l.id}-${l.at}`} className="log-line">
              <span className={`lvl-${l.level}`}>{l.level}</span>
              {' '}{l.at}
              {l.fireIndex != null ? ` · fire#${l.fireIndex}` : ''}
              {l.runId ? ` · run ${String(l.runId).slice(0, 8)}` : ''}
              {l.workerId ? ` · ${l.workerId}` : ''}
              {' — '}{l.message}
            </div>
          ))}
        </div>
      </div>
    </div>
  )
}

function statusClass(status) {
  if (status === 'SUCCEEDED') return 'ok'
  if (status === 'FAILED' || status === 'DLQ') return 'bad'
  if (status === 'RETRYING' || status === 'RUNNING') return 'warn'
  return ''
}

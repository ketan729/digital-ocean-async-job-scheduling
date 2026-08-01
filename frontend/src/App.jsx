import { useState } from 'react'
import SubmitForm from './components/SubmitForm'
import DefinitionView from './components/DefinitionView'
import QueueAdmin from './components/QueueAdmin'

export default function App() {
  const [tab, setTab] = useState('submit')
  const [definitionId, setDefinitionId] = useState('')
  const [runId, setRunId] = useState('')

  return (
    <div className="app">
      <header>
        <div>
          <h1>Job Queue</h1>
          <p>Priority lanes, per-queue DLQ, cron cutoffs, worker affinity</p>
        </div>
      </header>

      <div className="tabs">
        <button className={tab === 'submit' ? 'active' : ''} onClick={() => setTab('submit')}>Submit</button>
        <button className={tab === 'jobs' ? 'active' : ''} onClick={() => setTab('jobs')}>Jobs / Logs</button>
        <button className={tab === 'queues' ? 'active' : ''} onClick={() => setTab('queues')}>Queues</button>
      </div>

      {tab === 'submit' && (
        <SubmitForm
          onSubmitted={({ definitionId: d, runId: r }) => {
            setDefinitionId(d || '')
            setRunId(r || '')
            setTab('jobs')
          }}
        />
      )}
      {tab === 'jobs' && (
        <DefinitionView
          definitionId={definitionId}
          runId={runId}
          onDefinitionIdChange={setDefinitionId}
          onRunIdChange={setRunId}
        />
      )}
      {tab === 'queues' && <QueueAdmin onSelectRun={(id) => { setRunId(id); setTab('jobs') }} />}
    </div>
  )
}

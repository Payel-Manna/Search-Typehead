import { useEffect, useState } from 'react'
import { fetchTrending } from './api.js'

export default function Trending({ refreshKey }) {
  const [items, setItems] = useState([])
  const [status, setStatus] = useState('loading')

  useEffect(() => {
    const controller = new AbortController()
    setStatus('loading')
    fetchTrending(controller.signal)
      .then((results) => {
        setItems(results)
        setStatus('idle')
      })
      .catch((err) => {
        if (err.name === 'AbortError') return
        setStatus('error')
      })
    return () => controller.abort()
  }, [refreshKey])

  if (status === 'loading' && items.length === 0) {
    return (
      <section className="trending">
        <h2>Trending now</h2>
        <p className="panel-message">Loading trending searches</p>
      </section>
    )
  }

  if (status === 'error') {
    return (
      <section className="trending">
        <h2>Trending now</h2>
        <p className="panel-message panel-message-error">Couldn't load trending searches.</p>
      </section>
    )
  }

  if (items.length === 0) {
    return (
      <section className="trending">
        <h2>Trending now</h2>
        <p className="panel-message">Nothing trending yet. Search something to get started.</p>
      </section>
    )
  }

  return (
    <section className="trending">
      <h2>Trending now</h2>
      <ol className="trending-list">
        {items.map((item) => (
          <li key={item.query}>
            <span className="trending-query">{item.query}</span>
            <span className="trending-count">{item.count.toLocaleString()}</span>
          </li>
        ))}
      </ol>
    </section>
  )
}

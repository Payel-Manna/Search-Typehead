import { useEffect, useRef, useState } from 'react'
import { fetchSuggestions, submitSearch } from './api.js'
import { useDebouncedValue } from './useDebouncedValue.js'

export default function SearchBox({ onSearched, onDropdownToggle }) {
  const [query, setQuery] = useState('')
  const [suggestions, setSuggestions] = useState([])
  const [activeIndex, setActiveIndex] = useState(-1)
  const [status, setStatus] = useState('idle') // idle | loading | error
  const [isOpen, setIsOpen] = useState(false)
  const [submitMessage, setSubmitMessage] = useState(null)

  const debouncedQuery = useDebouncedValue(query, 200)
  const containerRef = useRef(null)
  const abortRef = useRef(null)

  useEffect(() => {
    onDropdownToggle?.(isOpen)
  }, [isOpen, onDropdownToggle])

  useEffect(() => {
    const trimmed = debouncedQuery.trim()
    if (trimmed.length === 0) {
      setSuggestions([])
      setStatus('idle')
      setIsOpen(false)
      return
    }

    if (abortRef.current) abortRef.current.abort()
    const controller = new AbortController()
    abortRef.current = controller

    setStatus('loading')
    fetchSuggestions(trimmed, controller.signal)
      .then((results) => {
        setSuggestions(results)
        setActiveIndex(-1)
        setStatus('idle')
        setIsOpen(true)
      })
      .catch((err) => {
        if (err.name === 'AbortError') return
        setStatus('error')
        setIsOpen(true)
      })

    return () => controller.abort()
  }, [debouncedQuery])

  // Close the dropdown on outside click.
  useEffect(() => {
    function handleClick(e) {
      if (containerRef.current && !containerRef.current.contains(e.target)) {
        setIsOpen(false)
      }
    }
    document.addEventListener('mousedown', handleClick)
    return () => document.removeEventListener('mousedown', handleClick)
  }, [])

  async function runSearch(value) {
    const trimmed = value.trim()
    if (!trimmed) return
    setIsOpen(false)
    try {
      const res = await submitSearch(trimmed)
      setSubmitMessage(res.message)
      onSearched?.()
    } catch {
      setSubmitMessage('Could not record this search')
    }
  }

  function handleKeyDown(e) {
    if (!isOpen || suggestions.length === 0) {
      if (e.key === 'Enter') runSearch(query)
      return
    }

    if (e.key === 'ArrowDown') {
      e.preventDefault()
      setActiveIndex((i) => (i + 1) % suggestions.length)
    } else if (e.key === 'ArrowUp') {
      e.preventDefault()
      setActiveIndex((i) => (i <= 0 ? suggestions.length - 1 : i - 1))
    } else if (e.key === 'Enter') {
      e.preventDefault()
      const chosen = activeIndex >= 0 ? suggestions[activeIndex].query : query
      setQuery(chosen)
      runSearch(chosen)
    } else if (e.key === 'Escape') {
      setIsOpen(false)
    }
  }

  function handleSelect(suggestion) {
    setQuery(suggestion.query)
    runSearch(suggestion.query)
  }

  return (
    <div className="search-shell" ref={containerRef}>
      <div className="search-field">
        <svg className="search-icon" width="18" height="18" viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <circle cx="11" cy="11" r="7" stroke="currentColor" strokeWidth="2" />
          <line x1="16.5" y1="16.5" x2="21" y2="21" stroke="currentColor" strokeWidth="2" strokeLinecap="round" />
        </svg>
        <input
          type="text"
          value={query}
          onChange={(e) => {
            setQuery(e.target.value)
            setSubmitMessage(null)
          }}
          onKeyDown={handleKeyDown}
          onFocus={() => suggestions.length > 0 && setIsOpen(true)}
          placeholder="Search anything"
          aria-label="Search"
          aria-expanded={isOpen}
          aria-autocomplete="list"
          autoComplete="off"
        />
        <button
          className="search-submit"
          onClick={() => runSearch(query)}
          aria-label="Search"
          type="button"
        >
          Search
        </button>
      </div>

      {isOpen && (
        <div className="suggestion-panel" role="listbox">
          {status === 'error' && (
            <div className="panel-message panel-message-error">
              Couldn't load suggestions. Check your connection and try again.
            </div>
          )}
          {status !== 'error' && suggestions.length === 0 && (
            <div className="panel-message">No matches for "{debouncedQuery.trim()}"</div>
          )}
          {status !== 'error' &&
            suggestions.map((s, i) => (
              <button
                key={s.query}
                role="option"
                aria-selected={i === activeIndex}
                className={`suggestion-row ${i === activeIndex ? 'is-active' : ''}`}
                onMouseEnter={() => setActiveIndex(i)}
                onClick={() => handleSelect(s)}
                type="button"
              >
                <span className="suggestion-text">{s.query}</span>
                <span className="suggestion-count">{formatCount(s.count)}</span>
              </button>
            ))}
        </div>
      )}

      {submitMessage && <p className="submit-feedback">{submitMessage}</p>}
    </div>
  )
}

function formatCount(n) {
  if (n >= 1_000_000) return `${(n / 1_000_000).toFixed(1)}M`
  if (n >= 1_000) return `${(n / 1_000).toFixed(1)}K`
  return String(n)
}

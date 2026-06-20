import { useState } from 'react'
import SearchBox from './SearchBox.jsx'
import Trending from './Trending.jsx'
import './App.css'

export default function App() {
  const [refreshKey, setRefreshKey] = useState(0)
  const [isSearchActive, setIsSearchActive] = useState(false)

  return (
    <main className="page">
      <div className="page-inner">
        <SearchBox
          onSearched={() => setRefreshKey((k) => k + 1)}
          onDropdownToggle={setIsSearchActive}
        />
        <div className={`trending-wrap ${isSearchActive ? 'is-hidden' : ''}`}>
          <Trending refreshKey={refreshKey} />
        </div>
      </div>
    </main>
  )
}

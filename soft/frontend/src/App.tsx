import { useCallback, useEffect, useRef, useState } from 'react'
import { api, apiDelete } from './api'
import { useLiveState } from './useLiveState'
import { PreparationPanel, DeparturePanel } from './PreparationPanel'
import type { Allocation, Crew, DemoState, Expedition, ExpeditionSummary, Loot, Role, Session } from './types'

type Tab = 'overview' | 'expeditions' | 'crew' | 'shipyard' | 'resources' | 'results' | 'history'
type Notice = { kind: 'ok' | 'error'; text: string } | null
type Perform = <T>(work: () => Promise<T>, success: string, after?: (result: T) => void) => Promise<void>
type ModuleProps = { state: DemoState; session: Session; busy: boolean; perform: Perform }
type NavigationItem = { tab: Tab; icon: string; label: string }

const roleNames: Record<Role, string> = {
  JARL: 'Ярл', NAVIGATOR: 'Навигатор', SHIPBUILDER: 'Кораблестроитель', PRIEST: 'Жрец', WARRIOR: 'Воин', VILLAGER: 'Житель деревни'
}
const resourceNames: Record<string, string> = {
  WOOD: 'Дерево', CLOTH: 'Ткань', RESIN: 'Смола',
  GOLD: 'Золото', PROVISIONS: 'Провизия', THRALLS: 'Пленные'
}
const navigationByRole: Record<Role, NavigationItem[]> = {
  JARL: [
    { tab: 'overview', icon: '⌂', label: 'Обзор' },
    { tab: 'expeditions', icon: '↗', label: 'Походы' },
    { tab: 'crew', icon: '●', label: 'Команда' },
    { tab: 'shipyard', icon: '◇', label: 'Верфь' },
    { tab: 'resources', icon: '▦', label: 'Ресурсы' },
    { tab: 'results', icon: '○', label: 'Итоги' },
    { tab: 'history', icon: '≡', label: 'История' }
  ],
  NAVIGATOR: [{ tab: 'expeditions', icon: '↗', label: 'Маршруты' }],
  WARRIOR: [{ tab: 'crew', icon: '●', label: 'Команда' }],
  VILLAGER: [{ tab: 'resources', icon: '▦', label: 'Склад' }],
  SHIPBUILDER: [
    { tab: 'shipyard', icon: '◇', label: 'Верфь' },
    { tab: 'resources', icon: '▦', label: 'Ресурсы' }
  ],
  PRIEST: [{ tab: 'shipyard', icon: '◇', label: 'Верфь' }]
}

function defaultTab(role: Role): Tab { return navigationByRole[role][0].tab }

function App() {
  const [session, setSession] = useState<Session | null>(() => {
    const saved = localStorage.getItem('drakkar-session')
    return saved ? JSON.parse(saved) as Session : null
  })
  const [tab, setTab] = useState<Tab>('overview')
  const [notice, setNotice] = useState<Notice>(null)
  const [busy, setBusy] = useState(false)

  const expireSession = useCallback(() => {
    localStorage.removeItem('drakkar-session')
    setSession(null)
    setNotice({ kind: 'error', text: 'Сессия истекла. Войдите снова.' })
  }, [])
  const { state, connected, refresh: loadState } = useLiveState(session, expireSession)
  useEffect(() => {
    if (!notice) return
    const timer = window.setTimeout(() => setNotice(null), 5000)
    return () => window.clearTimeout(timer)
  }, [notice])

  async function login(username: string, password: string) {
    setBusy(true)
    try {
      const next = await api<Session>('/api/auth/login', undefined, { username, password })
      localStorage.setItem('drakkar-session', JSON.stringify(next))
      setSession(next)
      setTab(defaultTab(next.role))
      setNotice({ kind: 'ok', text: `Вход выполнен: ${next.displayName}` })
    } catch (error) {
      setNotice({ kind: 'error', text: messageOf(error) })
    } finally {
      setBusy(false)
    }
  }

  async function logout() {
    if (!session) return
    setBusy(true)
    try {
      await api<void>('/api/auth/logout', session.token, {})
    } finally {
      localStorage.removeItem('drakkar-session')
      setSession(null)
      setBusy(false)
    }
  }

  async function perform<T>(work: () => Promise<T>, success: string, after?: (result: T) => void) {
    setBusy(true)
    try {
      const result = await work()
      after?.(result)
      await loadState()
      setNotice({ kind: 'ok', text: success })
    } catch (error) {
      await loadState()
      setNotice({ kind: 'error', text: messageOf(error) })
    } finally {
      setBusy(false)
    }
  }

  if (!session) return <LoginScreen busy={busy} onLogin={login} notice={notice} />

  const roleNavigation = navigationByRole[session.role]
  const activeNavigation = roleNavigation.find(item => item.tab === tab) ?? roleNavigation[0]
  const activeTab = activeNavigation.tab

  return <div className="app-shell">
    <aside className="sidebar">
      <div className="brand"><div className="brand-mark">D</div><strong>Drakkar ERP</strong></div>
      <nav>
        {roleNavigation.map(item => <NavItem key={item.tab} active={activeTab === item.tab} icon={item.icon} label={item.label} onClick={() => setTab(item.tab)} />)}
      </nav>
      <button className="logout-button" disabled={busy} onClick={() => void logout()}>Выйти</button>
    </aside>

    <main>
      <header className="topbar">
        <h1>{tabTitle(activeTab)}</h1>
        <div className="user-context">
          {!connected && <small className="connection-status">Восстанавливаем связь…</small>}
          <div className="current-settlement"><small>Поселение</small><b>{state?.activeSettlementName ?? '—'}</b></div>
          <div className="current-user"><b>{session.displayName}</b><small>{roleNames[session.role]}</small></div>
        </div>
      </header>
      {notice && <div className={`notice ${notice.kind}`}><span>{notice.kind === 'ok' ? '✓' : '!'}</span>{notice.text}</div>}
      {!state ? <Loading /> : <div className="content">
        {activeTab === 'overview' && <Overview state={state} session={session} busy={busy} perform={perform} />}
        {activeTab === 'expeditions' && <ExpeditionsModule state={state} session={session} busy={busy} perform={perform} />}
        {activeTab === 'crew' && <CrewModule state={state} session={session} busy={busy} perform={perform} />}
        {activeTab === 'shipyard' && <ShipyardModule state={state} session={session} busy={busy} perform={perform} />}
        {activeTab === 'resources' && <ResourcesModule state={state} session={session} busy={busy} perform={perform} />}
        {activeTab === 'results' && <ResultsModule state={state} session={session} busy={busy} perform={perform} />}
        {activeTab === 'history' && <HistoryModule state={state} session={session} />}
      </div>}
    </main>
  </div>
}

function LoginScreen({ busy, onLogin, notice }: { busy: boolean; onLogin: (username: string, password: string) => Promise<void>; notice: Notice }) {
  const [username, setUsername] = useState('ragnar')
  const [password, setPassword] = useState('raven-2026')
  return <div className="login-page"><section className="login-panel">
    <div className="login-brand"><div className="brand-mark">D</div><strong>Drakkar ERP</strong></div>
    <h1>Вход в систему</h1><p>Введите данные своей учётной записи.</p>
    <form className="login-form" onSubmit={event => { event.preventDefault(); void onLogin(username, password) }}>
      <label><span>Логин</span><input autoComplete="username" value={username} onChange={event => setUsername(event.target.value)} /></label>
      <label><span>Пароль</span><input autoComplete="current-password" type="password" value={password} onChange={event => setPassword(event.target.value)} /></label>
      <button className="primary" type="submit" disabled={busy || !username.trim() || !password}>{busy ? 'Вход…' : 'Войти'}</button>
    </form>
    <div className="demo-accounts"><span>Каттегат: ragnar / raven-2026</span><span>Бирка: erik / birka-2026</span><span>Навигатор: leif / route-2026</span><span>Житель деревни: gudrun / storehouse-2026</span></div>
    {notice && <div className={`notice ${notice.kind}`}>{notice.text}</div>}
  </section></div>
}

function Overview({ state, session, busy, perform }: ModuleProps) {
  const current = state.expeditions.filter(item => item.status !== 'COMPLETED')
  const completed = state.expeditions.filter(item => item.status === 'COMPLETED')
  const readyShips = state.ships.filter(item => item.stage === 4).length
  const stockTotal = state.stock.reduce((sum, item) => sum + item.quantity, 0)
  return <>
    <section className="metric-grid">
      <Metric label="Текущие походы" value={String(current.length)} detail="подготовка и плавание" tone="amber" />
      <Metric label="Готовые корабли" value={String(readyShips)} detail={`всего кораблей: ${state.ships.length}`} tone="blue" />
      <Metric label="Ресурсы" value={String(stockTotal)} detail="единиц на складе" tone="green" />
      <Metric label="Завершено" value={String(completed.length)} detail="походов в истории" tone="red" />
    </section>
    <section className="panel overview-list">
      <PanelHead overline="Сводка готовности" title="Текущие походы" />
      {current.length ? <div className="readiness-table">
        <div className="tr th"><span>Поход</span><span>Команда</span><span>Корабли</span><span>Ресурсы</span><span>Маршрут</span><span>Статус</span></div>
        {current.map(expedition => <ReadinessRow key={expedition.id} expedition={expedition} />)}
      </div> : <Empty title="Нет текущих походов" />}
    </section>
    {session.role === 'JARL' && state.demoResetAvailable && <button className="text-button" disabled={busy} onClick={() => void perform(() => api('/api/demo/reset', session.token, {}), 'Демо-данные восстановлены')}>↻ Восстановить исходные данные</button>}
  </>
}

const readinessGroups: { label: string; codes: string[] }[] = [
  { label: 'Команда', codes: ['CREW_NOT_CONFIRMED', 'CREW_DECISIONS_PENDING'] },
  { label: 'Корабли', codes: ['FLEET_NOT_READY', 'FLEET_CAPACITY_INSUFFICIENT'] },
  { label: 'Ресурсы', codes: ['SUPPLIES_REQUIRED', 'RESERVATION_REQUIRED', 'INSUFFICIENT_STOCK'] },
  { label: 'Маршрут', codes: ['ROUTE_REQUIRED'] }
]

function ReadinessRow({ expedition }: { expedition: Expedition }) {
  const blockers = expedition.preparation?.readiness?.blockers ?? []
  const preparing = expedition.status === 'PREPARATION'
  return <div className="tr">
    <span><b>{expedition.name}</b><small>{expedition.target}</small></span>
    {readinessGroups.map(group => {
      const problems = blockers.filter(item => group.codes.includes(item.code))
      const ok = !preparing || problems.length === 0
      if (!preparing) return <span key={group.label} className="readiness-cell">—</span>
      return <span key={group.label} className={ok ? 'readiness-cell ok' : 'readiness-cell problem'} title={problems.map(item => item.message).join('; ')}>{ok ? '✓ Готово' : '! ' + problems[0].message}</span>
    })}
    <span><Status value={expedition.status} /></span>
  </div>
}

function CreateExpeditionForm({ session, busy, perform, onCreated }: Omit<ModuleProps, 'state'> & { onCreated: (id: number) => void }) {
  const [open, setOpen] = useState(false)
  const [name, setName] = useState('')
  const [target, setTarget] = useState('')
  const [plannedDeparture, setPlannedDeparture] = useState('')
  if (!open) return <button className="primary" disabled={busy} onClick={() => setOpen(true)}>+ Новый поход</button>
  return <form className="create-expedition" onSubmit={event => {
    event.preventDefault()
    void perform(() => api<{ message: string }>('/api/expeditions', session.token, { name, target, plannedDeparture }), 'Поход создан', result => {
      setOpen(false); setName(''); setTarget(''); setPlannedDeparture('')
      onCreated(Number(result.message))
    })
  }}>
    <fieldset disabled={busy}>
      <label><span>Название</span><input value={name} maxLength={160} onChange={event => setName(event.target.value)} /></label>
      <label><span>Цель</span><input value={target} maxLength={240} onChange={event => setTarget(event.target.value)} /></label>
      <label><span>Дата выхода</span><input type="date" value={plannedDeparture} onChange={event => setPlannedDeparture(event.target.value)} /></label>
      <div className="button-row">
        <button className="primary" disabled={!name.trim() || !target.trim() || !plannedDeparture}>Создать</button>
        <button type="button" className="secondary" onClick={() => setOpen(false)}>Отмена</button>
      </div>
    </fieldset>
  </form>
}

function ExpeditionsModule({ state, session, busy, perform }: ModuleProps) {
  const current = state.expeditions.filter(item => item.status !== 'COMPLETED' && item.status !== 'CANCELLED')
  const [selectedId, setSelectedId] = useState<number | ''>(current[0]?.id ?? '')
  const selected = current.find(item => item.id === selectedId) ?? current[0]
  const creator = session.role === 'JARL' && <CreateExpeditionForm session={session} busy={busy} perform={perform} onCreated={setSelectedId} />
  if (!current.length) return <section className="panel"><Empty title="Нет текущих походов" text="Завершённые походы находятся в истории" />{creator}</section>
  return <section className="list-detail">
    <div className="panel compact-list-panel">
      <PanelHead overline="В работе" title={`Походы · ${current.length}`} />
      {creator}
      <ExpeditionList expeditions={current} selectedId={selected?.id} onSelect={setSelectedId} />
    </div>
    <div className="panel expedition-detail-panel">
      {selected && <ExpeditionDetails key={selected.id} expedition={selected} state={state} session={session} busy={busy} perform={perform} />}
    </div>
  </section>
}

function ExpeditionList({ expeditions, selectedId, onSelect }: { expeditions: Expedition[]; selectedId?: number; onSelect?: (id: number) => void }) {
  return <div className="expedition-list">
    {expeditions.map(expedition => <button key={expedition.id} className={selectedId === expedition.id ? 'expedition-list-item selected' : 'expedition-list-item'} onClick={() => onSelect?.(expedition.id)}>
      <span><b>{expedition.name}</b><small>{expedition.target}</small></span>
      <span><Status value={expedition.status} /><small>{dateOf(expedition.plannedDeparture)}</small></span>
    </button>)}
  </div>
}

function ExpeditionDetails({ expedition, state, session, busy, perform }: { expedition: Expedition } & ModuleProps) {
  const freeShips = state.ships.filter(ship => ship.available && ship.stage === 4)
  const [shipId, setShipId] = useState(freeShips[0]?.id ?? '')
  const [typeCode, setTypeCode] = useState(state.shipTypes[0]?.code ?? '')
  const [shipName, setShipName] = useState('Новый корабль')
  const selectedType = state.shipTypes.find(type => type.code === typeCode)
  const readyShortage = Math.max(0, expedition.crewSize - expedition.readyCapacity)
  const plannedShortage = Math.max(0, expedition.crewSize - expedition.plannedCapacity)
  const capacityCoverage = expedition.crewSize === 0 ? 0 : Math.min(100, expedition.readyCapacity / expedition.crewSize * 100)
  const canManage = session.role === 'JARL' && expedition.status === 'PREPARATION'
  const expeditionCrew = state.crew.filter(member => member.expeditionId === expedition.id)
  const crewOnBoard = expeditionCrew.filter(member => member.participationStatus === 'CONFIRMED' || (expedition.status === 'PREPARATION' && member.participationStatus === 'PENDING'))
  const canStart = expedition.preparation?.readiness?.ready ?? false
  const canPlanRoute = session.role === 'NAVIGATOR' && expedition.status === 'PREPARATION'
  return <>
    <div className="detail-heading">
      <div><span>Карточка похода</span><h2>{expedition.name}</h2><p>{expedition.target} · выход {dateOf(expedition.plannedDeparture)}{expedition.startedAt ? ` · начат ${dateTimeOf(expedition.startedAt)}` : ''}</p></div>
      <Status value={expedition.status} />
    </div>
    {session.role !== 'NAVIGATOR' && <div className="capacity-block">
      <div><span>Места для приглашённой команды</span><b>{expedition.readyCapacity} мест · {expedition.crewSize} чел.</b></div>
      <div className="capacity-bar"><i style={{ width: `${capacityCoverage}%` }} /></div>
      <small>{expedition.crewSize === 0 ? 'Сначала пригласите участников похода.' : readyShortage ? `Не хватает ${readyShortage} мест. С учётом строящихся доступно ${expedition.plannedCapacity}.` : 'Готовых мест достаточно для всех приглашённых.'}</small>
    </div>}
    <h3>Флот похода</h3>
    <div className="fleet-list">
      {expedition.fleet.map(ship => <div key={ship.id}><span className={ship.ready ? 'ship-state ready' : 'ship-state building'}>{ship.ready ? '✓' : ship.stage}</span><span><b>{ship.name}</b><small>{ship.typeName} · {ship.capacity} мест</small></span><Status value={ship.ready ? 'READY' : 'IN_CONSTRUCTION'} />{canManage && <button className="remove-ship" aria-label={`Убрать корабль ${ship.name}`} title="Убрать из похода" disabled={busy} onClick={() => void perform(() => apiDelete(`/api/expeditions/${expedition.id}/ships/${ship.id}`, session.token), 'Корабль убран из похода')}>×</button>}</div>)}
      {!expedition.fleet.length && <Empty title="Корабли не назначены" />}
    </div>
    {session.role !== 'NAVIGATOR' && <>
      <div className="crew-section-heading"><h3>{expedition.status === 'SAILING' ? `Команда в походе · ${crewOnBoard.length}` : `Команда похода · ${crewOnBoard.length}`}</h3>{expedition.status === 'SAILING' && <small>Участники в плавании недоступны для назначения в другие походы</small>}</div>
      <CrewRoster members={crewOnBoard} away={expedition.status === 'SAILING'} />
    </>}
    {expedition.preparation && (canManage
      ? <PreparationPanel expedition={expedition} session={session} busy={busy} perform={perform} />
      : canPlanRoute
        ? <PreparationPanel expedition={expedition} session={session} busy={busy} perform={perform} routeOnly />
        : <DeparturePanel preparation={expedition.preparation} />)}
    {canManage && <div className="launch-box">
      <div><b>Готовность к выходу</b><small>Поход начнётся, когда выполнены все условия</small></div>
      <ul>{canStart ? <li className="ready"><span>✓</span>Команда, флот, маршрут и припасы готовы</li>
        : expedition.preparation?.readiness?.blockers.map(item => <li key={item.code + item.message}>{item.message.replace(/PROVISIONS/g, 'провизия').replace(/WOOD/g, 'дерево').replace(/CLOTH/g, 'ткань').replace(/RESIN/g, 'смола').replace(/GOLD/g, 'золото').replace(/THRALLS/g, 'пленные')}</li>)}</ul>
      <button className="primary" disabled={busy || !canStart} onClick={() => void perform(() => api(`/api/expeditions/${expedition.id}/start`, session.token, { expectedVersion: expedition.version }), 'Поход начат')}>Начать поход</button>
    </div>}
    {canManage && <div className="fleet-actions">
      <div className="action-box">
        <b>Добавить готовый корабль</b>
        {freeShips.length ? <div className="inline-action"><select value={shipId} onChange={event => setShipId(Number(event.target.value))}>{freeShips.map(ship => <option key={ship.id} value={ship.id}>{ship.name} · {ship.capacity} мест</option>)}</select><button className="secondary" disabled={busy || !shipId} onClick={() => void perform(() => api(`/api/expeditions/${expedition.id}/ships`, session.token, { shipId }), 'Корабль добавлен во флот')}>Добавить</button></div> : <small>Свободных готовых кораблей нет</small>}
      </div>
      <div className="action-box">
        <b>{plannedShortage ? `Запросить строительство · не хватает ${plannedShortage} мест` : 'Плановая вместимость набрана'}</b>
        <div className="request-fields"><input value={shipName} onChange={event => setShipName(event.target.value)} /><select value={typeCode} onChange={event => setTypeCode(event.target.value)}>{state.shipTypes.map(type => <option key={type.code} value={type.code}>{type.name} · {type.capacity} мест</option>)}</select></div>
        {selectedType && <div className="recipe-line">Нужно: {selectedType.recipe.map(item => `${resourceNames[item.resource]} ${item.quantity}`).join(' · ')}</div>}
        <button className="primary" disabled={busy || !shipName.trim() || !typeCode || plannedShortage === 0} onClick={() => void perform(() => api(`/api/expeditions/${expedition.id}/ship-requests`, session.token, { shipName, shipTypeCode: typeCode }), 'Заказ передан на верфь')}>{plannedShortage ? 'Передать заказ на верфь' : 'Новый корабль не требуется'}</button>
      </div>
    </div>}
    <AuditTimeline events={expedition.audit} />
  </>
}

function CrewModule({ state, session, busy, perform }: ModuleProps) {
  const candidates = state.expeditions.filter(item => item.status === 'PREPARATION')
  const ownActive = state.expeditions.find(item => state.crew.some(member => member.expeditionId === item.id && member.userId === session.userId && item.status !== 'COMPLETED'))
  const [expeditionId, setExpeditionId] = useState(ownActive?.id ?? candidates[0]?.id ?? state.expeditions[0]?.id ?? '')
  const expedition = state.expeditions.find(item => item.id === expeditionId) ?? ownActive ?? candidates[0]
  const members = state.crew.filter(item => item.expeditionId === expedition?.id && item.participationStatus !== 'REMOVED')
  const editable = session.role === 'JARL' && expedition?.status === 'PREPARATION'
  const [userId, setUserId] = useState(state.availableUsers[0]?.id ?? '')
  const [expeditionRole, setExpeditionRole] = useState('разведчик')
  const pendingMine = state.crew.find(item => item.userId === session.userId && item.participationStatus === 'PENDING' && state.expeditions.some(e => e.id === item.expeditionId && e.status === 'PREPARATION'))
  const occupied = state.crew.filter(member => {
    const memberExpedition = state.expeditions.find(item => item.id === member.expeditionId)
    return (member.participationStatus === 'PENDING' || member.participationStatus === 'CONFIRMED') && (memberExpedition?.status === 'PREPARATION' || memberExpedition?.status === 'SAILING')
  })
  useEffect(() => {
    if (!state.availableUsers.some(user => user.id === userId)) setUserId(state.availableUsers[0]?.id ?? '')
  }, [state.availableUsers, userId])
  return <section className="module-grid">
    <div className="panel wide">
      <div className="module-title-row"><PanelHead overline="Состав" title={expedition?.name ?? 'Поход не найден'} />{candidates.length > 1 && <select value={expedition?.id} onChange={event => setExpeditionId(Number(event.target.value))}>{candidates.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}</select>}</div>
      <div className="table"><div className="tr th"><span>Участник</span><span>Роль</span><span>Статус</span></div>{members.map(member => <CrewRow key={member.id} member={member} expedition={expedition!} editable={editable && member.participationStatus !== 'DECLINED'} session={session} busy={busy} perform={perform} />)}</div>
      {session.role === 'JARL' && expedition?.status === 'PREPARATION' && <>{state.availableUsers.length ? <div className="inline-form"><select aria-label="Свободный участник" value={userId} onChange={event => setUserId(Number(event.target.value))}>{state.availableUsers.map(user => <option key={user.id} value={user.id}>{user.displayName}</option>)}</select><input aria-label="Роль в походе" value={expeditionRole} onChange={event => setExpeditionRole(event.target.value)} /><button className="primary" disabled={busy || !userId} onClick={() => void perform(() => api(`/api/expeditions/${expedition.id}/crew`, session.token, { userId, expeditionRole, expectedVersion: expedition.version }), 'Участник добавлен')}>Добавить</button></div> : <Empty title="Свободных жителей нет" text="Участники подготовительных и текущих походов уже заняты" />}<small className="availability-hint">Для назначения показаны только свободные жители поселения.</small></>}
    </div>
    <div className="panel side-panel"><PanelHead overline={session.role === 'JARL' ? 'Доступность команды' : 'Участие в походе'} title={session.role === 'JARL' ? 'Заняты сейчас' : 'Ответ воина'} />
      {session.role === 'JARL' ? occupied.length ? <div className="occupied-list">{occupied.map(member => { const active = state.expeditions.find(item => item.id === member.expeditionId); return <div key={member.id}><span><b>{member.userName}</b><small>{active?.name}</small></span><Status value={active?.status ?? member.participationStatus} /></div> })}</div> : <Empty title="Все жители свободны" /> : session.role !== 'WARRIOR' ? <RolePrompt role="WARRIOR" /> : pendingMine ? <><div className="assignment"><span>Назначение</span><b>{pendingMine.expeditionRole}</b></div><div className="button-stack"><button className="primary" disabled={busy} onClick={() => void perform(() => api(`/api/crew/${pendingMine.id}/decision`, session.token, { decision: 'CONFIRMED', expectedVersion: pendingMine.version }), 'Участие подтверждено')}>Подтвердить</button><button className="secondary danger" disabled={busy} onClick={() => void perform(() => api(`/api/crew/${pendingMine.id}/decision`, session.token, { decision: 'DECLINED', expectedVersion: pendingMine.version }), 'Отказ зафиксирован')}>Отказаться</button></div></> : <Empty title="Нет ожидающих назначений" />}
    </div>
  </section>
}

function CrewRow({ member, expedition, editable, session, busy, perform }: { member: Crew; expedition: Expedition; editable: boolean } & Omit<ModuleProps, 'state'>) {
  const [role, setRole] = useState(member.expeditionRole)
  useEffect(() => setRole(member.expeditionRole), [member.expeditionRole])
  return <div className="tr">
    <span><b>{member.userName}</b></span>
    <span>{editable ? <span className="inline-action">
      <input aria-label={`Роль участника ${member.userName}`} value={role} maxLength={80} onChange={event => setRole(event.target.value)} />
      <button className="secondary" disabled={busy || !role.trim() || role.trim() === member.expeditionRole} onClick={() => void perform(() => api(`/api/crew/${member.id}/role`, session.token, { expeditionRole: role, expectedVersion: expedition.version }), 'Роль изменена')}>Сохранить</button>
    </span> : member.expeditionRole}</span>
    <span><Status value={member.participationStatus} />{editable && <button className="remove-ship" aria-label={`Исключить ${member.userName}`} title="Исключить из команды" disabled={busy} onClick={() => void perform(() => api(`/api/crew/${member.id}/remove`, session.token, { expectedVersion: expedition.version }), 'Участник исключён')}>×</button>}</span>
  </div>
}

function ShipyardModule({ state, session, busy, perform }: ModuleProps) {
  const [selectedId, setSelectedId] = useState(state.ships[0]?.id ?? '')
  const ship = state.ships.find(item => item.id === selectedId) ?? state.ships[0]
  if (!ship) return <section className="panel"><Empty title="На верфи нет заказов" text={session.role === 'PRIEST' ? 'Нет кораблей, ожидающих благословения' : undefined} /></section>
  return <section className="list-detail shipyard-layout">
    <div className="panel compact-list-panel"><PanelHead overline="Корабли" title={`Верфь · ${state.ships.length}`} /><div className="ship-order-list">{state.ships.map(item => <button key={item.id} className={ship.id === item.id ? 'selected' : ''} onClick={() => setSelectedId(item.id)}><span><b>{item.name}</b><small>{item.typeName} · {item.capacity} мест</small></span><span><Status value={item.stage === 4 ? 'READY' : 'IN_CONSTRUCTION'} /><small>{item.progress}%</small></span></button>)}</div></div>
    <div className="panel ship-panel">
      <div className="detail-heading"><div><span>{ship.requestStatus ? 'Заказ на строительство' : 'Корабль'}</span><h2>{ship.name}</h2><p>{ship.expeditionName ? `Для похода «${ship.expeditionName}»` : `${ship.typeName} · ${ship.capacity} мест`}</p></div><Status value={ship.stage === 4 ? 'READY' : 'IN_CONSTRUCTION'} /></div>
      <div className="progress-head"><span>Текущий этап</span><b>{ship.stageName}</b><em>{ship.progress}%</em></div><div className="progress"><i style={{ width: `${ship.progress}%` }} /></div>
      <div className="stage-track">{['Лес', 'Каркас', 'Обшивка', 'Оснастка', 'Готов'].map((name, index) => <div key={name} className={index < ship.stage ? 'done' : index === ship.stage ? 'current' : ''}><span>{index < ship.stage ? '✓' : index + 1}</span><small>{name}</small></div>)}</div>
      <h3>Для текущего этапа</h3><div className="requirement-grid">{ship.requirements.length ? ship.requirements.map(req => <div key={req.resource} className={req.available >= req.quantity ? 'requirement enough' : 'requirement shortage'}><span>{resourceNames[req.resource]}</span><b>{req.quantity}</b><small>доступно {req.available}</small></div>) : <Empty title="Ресурсы не требуются" />}</div>
      {session.role === 'SHIPBUILDER' && <button className="primary large" disabled={busy || ship.stage === 4 || (ship.stage === 3 && !ship.blessed) || ship.requirements.some(req => req.available < req.quantity)} onClick={() => void perform(() => api(`/api/ships/${ship.id}/complete-stage`, session.token, { expectedVersion: ship.version }), 'Этап завершён, склад обновлён')}>Завершить этап →</button>}
      {ship.stage === 3 && <div className="blessing-inline"><div className={ship.blessed ? 'seal blessed' : 'seal'}>ᛉ</div><div><b>{ship.blessed ? 'Блот проведён' : 'Ожидается Жрец'}</b><small>Без подтверждения финальный этап не завершить</small></div>{session.role === 'PRIEST' && <button className="primary" disabled={busy || ship.blessed} onClick={() => void perform(() => api(`/api/ships/${ship.id}/bless`, session.token, {}), 'Благословение подтверждено')}>Подтвердить Блот</button>}</div>}
    </div>
  </section>
}

function ResourcesModule({ state, session, busy, perform }: ModuleProps) {
  const canEdit = session.role === 'JARL' || session.role === 'VILLAGER'
  const [resource, setResource] = useState('')
  const [quantity, setQuantity] = useState(0)
  if (!state.stock.length) return <section className="panel"><Empty title="Ресурсы недоступны для этой роли" /></section>
  return <section className="resource-layout">
    <div className="panel"><PanelHead overline="Текущие остатки" title="Склад" />
      {canEdit ? <div className="table stock-table">
        <div className="tr th"><span>Ресурс</span><span>Всего</span><span>В резерве</span><span>Доступно</span></div>
        {state.stock.map(item => <StockRow key={item.resource} item={item} session={session} busy={busy} perform={perform} />)}
        <form className="tr" onSubmit={event => {
          event.preventDefault()
          void perform(() => api(`/api/stock/${resource.trim().toUpperCase()}`, session.token, { quantity }), 'Ресурс добавлен', () => { setResource(''); setQuantity(0) })
        }}>
          <span><input aria-label="Код нового ресурса" placeholder="Новый ресурс, например IRON" value={resource} maxLength={32} onChange={event => setResource(event.target.value)} /></span>
          <span><input aria-label="Количество нового ресурса" type="number" min="0" value={quantity} onChange={event => setQuantity(Math.max(0, Math.floor(Number(event.target.value) || 0)))} /></span>
          <span /><span><button className="secondary" disabled={busy || !resource.trim() || state.stock.some(item => item.resource === resource.trim().toUpperCase())}>Добавить</button></span>
        </form>
      </div> : <div className="stock-grid">{state.stock.map(item => <div key={item.resource}><span>{resourceNames[item.resource] ?? item.resource}</span><b>{item.available}</b><small>доступно · всего {item.quantity}</small><small>в резерве {item.reserved}</small></div>)}</div>}
    </div>
    {state.shipTypes.length > 0 && <div className="panel"><PanelHead overline="Нормативы верфи" title="Рецепты кораблей" /><div className="recipe-cards">{state.shipTypes.map(type => <div key={type.code}><div><b>{type.name}</b><span>{type.capacity} мест</span></div><ul>{type.recipe.map(item => <li key={item.resource}><span>{resourceNames[item.resource]}</span><b>{item.quantity}</b></li>)}</ul></div>)}</div></div>}
  </section>
}

function StockRow({ item, session, busy, perform }: { item: DemoState['stock'][number] } & Omit<ModuleProps, 'state'>) {
  const [quantity, setQuantity] = useState(item.quantity)
  useEffect(() => setQuantity(item.quantity), [item.quantity, item.version])
  return <form className="tr" onSubmit={event => {
    event.preventDefault()
    void perform(() => api(`/api/stock/${item.resource}`, session.token, { quantity, expectedVersion: item.version }), 'Остаток сохранён')
  }}>
    <span><b>{resourceNames[item.resource] ?? item.resource}</b></span>
    <span className="inline-action"><input aria-label={`Остаток ${resourceNames[item.resource] ?? item.resource}`} type="number" min={item.reserved} value={quantity} onChange={event => setQuantity(Math.max(0, Math.floor(Number(event.target.value) || 0)))} /><button className="secondary" disabled={busy || quantity === item.quantity || quantity < item.reserved}>Сохранить</button></span>
    <span>{item.reserved}</span>
    <span>{item.available}</span>
  </form>
}

function ResultsModule({ state, session, busy, perform }: ModuleProps) {
  const sailing = state.expeditions.filter(item => item.status === 'SAILING')
  const [selectedId, setSelectedId] = useState(sailing[0]?.id ?? '')
  const expedition = state.expeditions.find(item => item.id === selectedId) ?? sailing[0]
  const crew = state.crew.filter(item => item.expeditionId === expedition?.id && item.participationStatus === 'CONFIRMED')
  const [loot, setLoot] = useState<Loot>({ gold: 100, provisions: 50, thralls: 10 })
  const [fallen, setFallen] = useState<number[]>([])
  const [calculated, setCalculated] = useState<{ key: string; revision: number; rows: Allocation[] } | null>(null)
  const revision = useRef(0)
  const mounted = useRef(true)
  const payload = { loot, fallenAssignmentIds: fallen, expectedVersion: expedition?.version ?? 0 }
  const key = JSON.stringify({ id: expedition?.id, ...payload })
  const latestKey = useRef(key)
  latestKey.current = key
  const preview = calculated?.key === key && calculated.revision === revision.current ? calculated.rows : []
  function invalidate() { revision.current++; setCalculated(null) }
  function setResource(field: keyof Loot, value: string) {
    invalidate()
    setLoot(old => ({ ...old, [field]: Math.max(0, Math.floor(Number(value) || 0)) }))
  }
  function toggleFallen(id: number) {
    invalidate()
    setFallen(old => old.includes(id) ? old.filter(item => item !== id) : [...old, id])
  }
  useEffect(() => {
    invalidate()
    setLoot({ gold: 100, provisions: 50, thralls: 10 })
    setFallen([])
  }, [expedition?.id])
  useEffect(() => { mounted.current = true; return () => { mounted.current = false } }, [])
  if (!expedition) return <section className="panel"><Empty title="Нет похода в плавании" /></section>
  const saved = expedition.status === 'COMPLETED'
  const allocations = saved ? state.allocations.filter(item => item.expeditionId === expedition.id) : preview
  function calculate() {
    const requestedKey = key
    const requestedRevision = revision.current
    void perform(() => api<Allocation[]>(`/api/expeditions/${expedition.id}/finalization-preview`, session.token, payload),
      'Расчёт завершён', rows => {
        if (mounted.current && latestKey.current === requestedKey && revision.current === requestedRevision)
          setCalculated({ key: requestedKey, revision: requestedRevision, rows })
      })
  }
  return <section className="module-grid results-grid">
    <div className="panel wide">
      <div className="module-title-row"><PanelHead overline={saved ? 'Итоги утверждены' : 'Завершение похода'} title={expedition.name} />
        <select aria-label="Поход для подведения итогов" value={expedition.id} onChange={event => { invalidate(); setSelectedId(Number(event.target.value)) }}>
          {saved && <option value={expedition.id}>{expedition.name} · завершён</option>}
          {sailing.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
        </select>
      </div>
      {saved ? <>
        <div className="history-summary"><div><span>Золото</span><b>{expedition.loot?.gold}</b></div><div><span>Провизия</span><b>{expedition.loot?.provisions}</b></div><div><span>Пленные</span><b>{expedition.loot?.thralls}</b></div></div>
        <CrewRoster members={crew} completed />
        <AuditTimeline events={expedition.audit} />
      </> : <>
        <h3>Фактическая добыча</h3>
        <div className="loot-grid">{(['gold', 'provisions', 'thralls'] as (keyof Loot)[]).map(field =>
          <label key={field}><span>{resourceNames[field.toUpperCase()]}</span><input type="number" min="0" value={loot[field]} onChange={event => setResource(field, event.target.value)} /></label>)}</div>
        <h3>Состав и потери</h3>
        <div className="casualty-list">{crew.map(member => <label key={member.id} className={fallen.includes(member.id) ? 'fallen' : ''}>
          <input type="checkbox" checked={fallen.includes(member.id)} onChange={() => toggleFallen(member.id)} /><span>{member.userName}<small>{member.expeditionRole}</small></span><b>{fallen.includes(member.id) ? 'Погиб' : 'Выжил'}</b>
        </label>)}</div>
        {session.role === 'JARL' && <div className="button-row">
          <button className="secondary" disabled={busy} onClick={calculate}>Рассчитать Вергельд</button>
          <button className="primary" disabled={busy || !preview.length} onClick={() => void perform(
            () => api<Allocation[]>(`/api/expeditions/${expedition.id}/finalize`, session.token, payload), 'Итоги утверждены', invalidate)}>Утвердить итоги</button>
        </div>}
      </>}
    </div>
    <div className="panel side-panel allocation-panel"><PanelHead overline={saved ? 'Утверждённые итоги' : 'Предварительный расчёт'} title="Распределение" />
      {allocations.length ? <AllocationList items={allocations} /> : <Empty title="Расчёт ещё не выполнен" />}
    </div>
  </section>
}

function AllocationList({ items }: { items: Allocation[] }) {
  return <div className="allocations">{items.map((item, index) => <div key={index}><span><b>{item.recipient}</b><small>{({ JARL: 'Ярл', WARRIOR: 'Воин', FAMILY: 'Семья погибшего', SETTLEMENT: 'Поселение' } as Record<string, string>)[item.category] ?? item.category}</small></span><code>{item.loot.gold} · {item.loot.provisions} · {item.loot.thralls}</code></div>)}</div>
}

function HistoryModule({ state, session }: { state: DemoState; session: Session }) {
  const [query, setQuery] = useState('')
  const [status, setStatus] = useState('COMPLETED')
  const [found, setFound] = useState<ExpeditionSummary[] | null>(null)
  const [error, setError] = useState('')
  const refreshKey = state.expeditions.map(item => `${item.id}:${item.version}`).join(',')
  useEffect(() => {
    const controller = new AbortController()
    const timer = window.setTimeout(() => {
      const params = new URLSearchParams({ query, status })
      api<ExpeditionSummary[]>(`/api/expeditions?${params}`, session.token, undefined, controller.signal)
        .then(rows => { setFound(rows); setError('') })
        .catch(reason => { if (!controller.signal.aborted) setError(messageOf(reason)) })
    }, 250)
    return () => { window.clearTimeout(timer); controller.abort() }
  }, [query, status, session.token, refreshKey])
  const results = found ?? []
  const [selectedId, setSelectedId] = useState<number | ''>('')
  const selected = state.expeditions.find(item => item.id === selectedId) ?? state.expeditions.find(item => item.id === results[0]?.id)
  const selectedCrew = state.crew.filter(item => item.expeditionId === selected?.id && item.participationStatus === 'CONFIRMED')
  return <section className="list-detail">
    <div className="panel compact-list-panel"><PanelHead overline="Архив" title={`Найдено · ${results.length}`} />
      <div className="history-filters">
        <input aria-label="Поиск по названию или цели" placeholder="Название или цель похода" value={query} maxLength={160} onChange={event => setQuery(event.target.value)} />
        <select aria-label="Статус похода" value={status} onChange={event => setStatus(event.target.value)}>
          <option value="">Все статусы</option><option value="PREPARATION">Подготовка</option><option value="SAILING">В плавании</option><option value="COMPLETED">Завершён</option>
        </select>
      </div>
      {error && <small className="field-error">{error}</small>}
      {found && !results.length ? <Empty title="Походы не найдены" /> : <div className="expedition-list">{results.map(item => <button key={item.id} className={selected?.id === item.id ? 'expedition-list-item selected' : 'expedition-list-item'} onClick={() => setSelectedId(item.id)}>
        <span><b>{item.name}</b><small>{item.target}</small></span>
        <span><Status value={item.status} /><small>{item.finalizedAt ? `завершён ${dateTimeOf(item.finalizedAt)}` : item.startedAt ? `начат ${dateTimeOf(item.startedAt)}` : `выход ${dateOf(item.plannedDeparture)}`}</small></span>
      </button>)}</div>}
    </div>
    <div className="panel history-card">{!selected ? <Empty title="Выберите поход" /> : <><div className="detail-heading"><div><span>{selected.status === 'COMPLETED' ? 'Завершённый поход' : 'Поход'}</span><h2>{selected.name}</h2><p>{selected.target} · выход {dateOf(selected.plannedDeparture)}{selected.startedAt ? ` · начат ${dateTimeOf(selected.startedAt)}` : ''}{selected.finalizedAt ? ` · итоги ${dateTimeOf(selected.finalizedAt)}` : ''}</p></div><Status value={selected.status} /></div>
      <div className="history-summary"><div><span>Золото</span><b>{selected.loot?.gold ?? 0}</b></div><div><span>Провизия</span><b>{selected.loot?.provisions ?? 0}</b></div><div><span>Пленные</span><b>{selected.loot?.thralls ?? 0}</b></div><div><span>Корабли</span><b>{selected.fleet.length}</b></div></div>
      <h3>Флот</h3><div className="fleet-chips">{selected.fleet.map(ship => <span key={ship.id}>{ship.name}<small>{ship.typeName} · {ship.capacity} мест</small></span>)}</div>
      <h3>Команда</h3><CrewRoster members={selectedCrew} completed />
      {selected.preparation && <DeparturePanel preparation={selected.preparation} />}<AuditTimeline events={selected.audit} />
    </>}</div>
  </section>
}

function CrewRoster({ members, away = false, completed = false }: { members: Crew[]; away?: boolean; completed?: boolean }) {
  if (!members.length) return <Empty title="Участники не назначены" />
  return <div className="crew-roster">{members.map(member => <div key={member.id}><span className="crew-avatar">{member.userName.slice(0, 1)}</span><span><b>{member.userName}</b><small>{member.expeditionRole}</small></span>{completed ? <b className={member.alive ? 'crew-safe' : 'crew-fallen'}>{member.alive ? 'Вернулся' : 'Погиб'}</b> : away ? <b className="crew-away">В походе</b> : <Status value={member.participationStatus} />}</div>)}</div>
}

function AuditTimeline({ events }: { events: Expedition['audit'] }) {
  return <div className="expedition-audit"><h3>История изменений</h3>{events.length ? <div className="audit-list">{events.map(event => <div key={event.id}><time>{dateTimeOf(event.happenedAt)}</time><i /><span><b>{eventLabel(event.eventType)}</b><small>{event.actorRole === 'SYSTEM' ? 'Система' : `${event.actorName ? `${event.actorName} · ` : ''}${roleNames[event.actorRole]}`}</small></span></div>)}</div> : <Empty title="Изменений пока нет" />}</div>
}

function Metric({ label, value, detail, tone }: { label: string; value: string; detail: string; tone: string }) { return <div className={`metric ${tone}`}><span>{label}</span><strong>{value}</strong><small>{detail}</small></div> }
function PanelHead({ overline, title }: { overline: string; title: string }) { return <div className="panel-head"><span>{overline}</span><h2>{title}</h2></div> }
function NavItem({ active, icon, label, onClick }: { active: boolean; icon: string; label: string; onClick: () => void }) { return <button className={active ? 'nav-item active' : 'nav-item'} onClick={onClick}><span>{icon}</span>{label}</button> }
function RolePrompt({ role }: { role: Role }) { return <div className="role-prompt"><span>⚿</span><div><b>Действие выполняет «{roleNames[role]}»</b><small>Войдите под учётной записью с этой ролью</small></div></div> }
function Empty({ title, text }: { title: string; text?: string }) { return <div className="empty-state"><b>{title}</b>{text && <span>{text}</span>}</div> }
function Loading() { return <div className="loading"><i /><span>Загрузка…</span></div> }
function Status({ value }: { value: string }) { const labels: Record<string, string> = { PREPARATION: 'Подготовка', SAILING: 'В плавании', COMPLETED: 'Завершён', PENDING: 'Ожидает ответа', CONFIRMED: 'Подтверждено', DECLINED: 'Отказ', REMOVED: 'Исключён', READY: 'Готов', IN_CONSTRUCTION: 'Строится' }; return <span className={`status ${value.toLowerCase()}`}>{labels[value] ?? value}</span> }
function messageOf(error: unknown) { return error instanceof Error ? error.message : 'Неизвестная ошибка' }
function dateOf(value: string) { return new Date(`${value}T12:00:00`).toLocaleDateString('ru-RU', { day: 'numeric', month: 'short', year: 'numeric' }) }
function dateTimeOf(value: string) { return new Date(value).toLocaleString('ru-RU', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) }
function tabTitle(tab: Tab) { return ({ overview: 'Обзор', expeditions: 'Походы', crew: 'Команда', shipyard: 'Верфь', resources: 'Ресурсы', results: 'Итоги похода', history: 'История походов' } as const)[tab] }
function eventLabel(value: string) { const labels: Record<string, string> = { CREW_MEMBER_ASSIGNED: 'Участник добавлен в команду', PARTICIPATION_CONFIRMED: 'Участие подтверждено', PARTICIPATION_DECLINED: 'Участник отказался от похода', SHIP_ASSIGNED: 'Корабль добавлен во флот', SHIP_REMOVED: 'Корабль убран из похода', SHIP_BUILD_REQUESTED: 'Запрошено строительство корабля', SHIP_STAGE_COMPLETED: 'Этап строительства завершён', SHIP_BLESSED: 'Корабль благословлён', EXPEDITION_STARTED: 'Поход начат', EXPEDITION_FINALIZED: 'Итоги похода утверждены', EXPEDITION_PLANNED: 'Поход запланирован', PREPARATION_UPDATED: 'Маршрут и припасы обновлены', RESOURCES_RESERVED: 'Припасы зарезервированы', RESERVATION_EXPIRED: 'Резерв освобождён по сроку', ROUTE_UPDATED: 'Маршрут обновлён', STOCK_UPDATED: 'Остаток склада изменён', CREW_ROLE_CHANGED: 'Роль участника изменена', CREW_MEMBER_REMOVED: 'Участник исключён из команды', LOOT_RECEIVED: 'Добыча принята на склад' }; return labels[value] ?? 'Изменение сохранено' }

export default App

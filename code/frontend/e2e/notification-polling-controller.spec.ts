import { expect, test } from '@playwright/test'
import {
  NotificationPollingController,
  type PollingTimer,
} from '../src/notifications/notificationPolling'

type Scheduled = { callback: () => void; delayMs: number; cancelled: boolean }

function harness(fetchUnreadCount: () => Promise<number> = async () => 0) {
  let eligible = true
  let visible = true
  const increases: Array<{ increase: number; total: number }> = []
  const scheduled: Scheduled[] = []
  const handles = new Map<PollingTimer, Scheduled>()
  const controller = new NotificationPollingController({
    fetchUnreadCount,
    isEligible: () => eligible,
    isVisible: () => visible,
    onIncrease: (increase, total) => increases.push({ increase, total }),
    schedule: (callback, delayMs) => {
      const item = { callback, delayMs, cancelled: false }
      const handle = {} as PollingTimer
      scheduled.push(item)
      handles.set(handle, item)
      return handle
    },
    cancel: handle => {
      const item = handles.get(handle)
      if (item) item.cancelled = true
    },
  })
  return {
    controller,
    increases,
    scheduled,
    setEligible: (value: boolean) => { eligible = value },
    setVisible: (value: boolean) => { visible = value },
    runLatest: () => {
      const item = [...scheduled].reverse().find(candidate => !candidate.cancelled)
      expect(item).toBeTruthy()
      item!.cancelled = true
      item!.callback()
    },
  }
}

const settle = async () => {
  await Promise.resolve()
  await Promise.resolve()
}

test('starts only for an eligible signed-in identity and does not duplicate an instance', async () => {
  let calls = 0
  const h = harness(async () => { calls += 1; return 2 })
  h.setEligible(false)
  h.controller.start('user-1')
  expect(calls).toBe(0)

  h.setEligible(true)
  h.controller.start('user-1')
  h.controller.start('user-1')
  await settle()
  expect(calls).toBe(1)
  expect(h.scheduled.filter(item => !item.cancelled)).toHaveLength(1)
})

test('establishes a baseline, reports only increases, and accepts decreases as the new baseline', async () => {
  const counts = [3, 5, 5, 1, 2]
  const h = harness(async () => counts.shift() ?? 0)
  h.controller.start('user-1')
  await settle()
  expect(h.increases).toEqual([])

  for (let index = 0; index < 4; index += 1) {
    h.runLatest()
    await settle()
  }
  expect(h.increases).toEqual([
    { increase: 2, total: 5 },
    { increase: 1, total: 2 },
  ])
})

test('pauses while hidden and refreshes immediately when visible again', async () => {
  let calls = 0
  const h = harness(async () => { calls += 1; return calls })
  h.controller.start('user-1')
  await settle()

  h.setVisible(false)
  h.controller.handleVisibilityChange()
  expect(h.scheduled.filter(item => !item.cancelled)).toHaveLength(0)

  h.setVisible(true)
  h.controller.handleVisibilityChange()
  await settle()
  expect(calls).toBe(2)
  expect(h.increases).toEqual([{ increase: 1, total: 2 }])
})

test('stops on logout or session ineligibility and ignores a late response after disposal', async () => {
  let resolveRequest: ((count: number) => void) | undefined
  const h = harness(() => new Promise<number>(resolve => { resolveRequest = resolve }))
  h.controller.start('user-1')
  h.controller.stop()
  resolveRequest?.(9)
  await settle()
  expect(h.increases).toEqual([])
  expect(h.scheduled.filter(item => !item.cancelled)).toHaveLength(0)

  h.controller.start('user-2')
  h.setEligible(false)
  h.controller.dispose()
  resolveRequest?.(10)
  await settle()
  expect(h.scheduled.filter(item => !item.cancelled)).toHaveLength(0)
})

test('backs off after failures and resets to 30 seconds after recovery', async () => {
  const outcomes: Array<number | Error> = [new Error('offline'), new Error('offline'), new Error('offline'), 4]
  const h = harness(async () => {
    const outcome = outcomes.shift() ?? 4
    if (outcome instanceof Error) throw outcome
    return outcome
  })
  h.controller.start('user-1')
  await settle()
  expect(h.scheduled.at(-1)?.delayMs).toBe(30_000)

  h.runLatest(); await settle()
  expect(h.scheduled.at(-1)?.delayMs).toBe(60_000)
  h.runLatest(); await settle()
  expect(h.scheduled.at(-1)?.delayMs).toBe(120_000)
  h.runLatest(); await settle()
  expect(h.scheduled.at(-1)?.delayMs).toBe(30_000)
})

test('never overlaps requests and refreshes the replacement identity after the old request settles', async () => {
  const resolvers: Array<(count: number) => void> = []
  let calls = 0
  const h = harness(() => {
    calls += 1
    return new Promise<number>(resolve => resolvers.push(resolve))
  })
  h.controller.start('user-1')
  h.controller.refreshNow()
  h.controller.start('user-2')
  expect(calls).toBe(1)

  resolvers[0](7)
  await settle()
  expect(calls).toBe(2)
  resolvers[1](1)
  await settle()
  expect(h.increases).toEqual([])
  expect(h.scheduled.filter(item => !item.cancelled)).toHaveLength(1)
})

export type PollingTimer = ReturnType<typeof setTimeout>

export interface NotificationPollingOptions {
  fetchUnreadCount: () => Promise<number>
  isEligible: () => boolean
  isVisible: () => boolean
  onIncrease: (increase: number, total: number) => void
  schedule?: (callback: () => void, delayMs: number) => PollingTimer
  cancel?: (timer: PollingTimer) => void
  baseIntervalMs?: number
  maxIntervalMs?: number
}

/**
 * Owns one unread-count polling lifecycle. The caller supplies authentication
 * and page-visibility state so this controller stays deterministic and does
 * not become another source of authorization decisions.
 */
export class NotificationPollingController {
  private readonly fetchUnreadCount: () => Promise<number>
  private readonly isEligible: () => boolean
  private readonly isVisible: () => boolean
  private readonly onIncrease: (increase: number, total: number) => void
  private readonly scheduleTimer: (callback: () => void, delayMs: number) => PollingTimer
  private readonly cancelTimer: (timer: PollingTimer) => void
  private readonly baseIntervalMs: number
  private readonly maxIntervalMs: number

  private identity: string | null = null
  private baseline: number | null = null
  private timer: PollingTimer | null = null
  private inFlight = false
  private refreshAfterFlight = false
  private failureCount = 0
  private generation = 0
  private disposed = false

  constructor(options: NotificationPollingOptions) {
    this.fetchUnreadCount = options.fetchUnreadCount
    this.isEligible = options.isEligible
    this.isVisible = options.isVisible
    this.onIncrease = options.onIncrease
    this.scheduleTimer = options.schedule ?? ((callback, delayMs) => setTimeout(callback, delayMs))
    this.cancelTimer = options.cancel ?? (timer => clearTimeout(timer))
    this.baseIntervalMs = options.baseIntervalMs ?? 30_000
    this.maxIntervalMs = options.maxIntervalMs ?? 120_000
  }

  start(identity: string): void {
    if (this.disposed || !identity || !this.isEligible()) return
    if (this.identity === identity) return

    this.stop()
    this.identity = identity
    this.baseline = null
    this.failureCount = 0
    this.requestRefresh()
  }

  stop(): void {
    this.generation += 1
    this.identity = null
    this.baseline = null
    this.failureCount = 0
    this.refreshAfterFlight = false
    this.clearTimer()
  }

  handleVisibilityChange(): void {
    if (this.disposed || this.identity === null) return
    if (!this.isVisible()) {
      this.clearTimer()
      return
    }
    this.clearTimer()
    this.requestRefresh()
  }

  refreshNow(): void {
    if (this.disposed || this.identity === null || !this.isVisible()) return
    this.clearTimer()
    this.requestRefresh()
  }

  dispose(): void {
    this.stop()
    this.disposed = true
  }

  private requestRefresh(): void {
    if (!this.canPoll()) return
    if (this.inFlight) {
      this.refreshAfterFlight = true
      return
    }
    void this.poll()
  }

  private async poll(): Promise<void> {
    if (!this.canPoll()) return
    const generation = this.generation
    const identity = this.identity
    this.inFlight = true
    let succeeded = false

    try {
      const count = await this.fetchUnreadCount()
      if (!this.isCurrent(generation, identity)) return
      const previous = this.baseline
      this.baseline = count
      this.failureCount = 0
      succeeded = true
      if (previous !== null && count > previous) this.onIncrease(count - previous, count)
    } catch {
      if (this.isCurrent(generation, identity)) this.failureCount += 1
    } finally {
      this.inFlight = false
      if (!this.isCurrent(generation, identity)) {
        if (this.refreshAfterFlight && this.canPoll()) {
          this.refreshAfterFlight = false
          this.requestRefresh()
        }
        return
      }
      if (this.refreshAfterFlight) {
        this.refreshAfterFlight = false
        this.requestRefresh()
        return
      }
      if (this.canPoll()) this.armTimer(succeeded ? this.baseIntervalMs : this.retryDelay())
    }
  }

  private retryDelay(): number {
    const exponent = Math.max(0, this.failureCount - 1)
    return Math.min(this.maxIntervalMs, this.baseIntervalMs * (2 ** exponent))
  }

  private armTimer(delayMs: number): void {
    this.clearTimer()
    this.timer = this.scheduleTimer(() => {
      this.timer = null
      this.requestRefresh()
    }, delayMs)
  }

  private clearTimer(): void {
    if (this.timer === null) return
    this.cancelTimer(this.timer)
    this.timer = null
  }

  private canPoll(): boolean {
    return !this.disposed && this.identity !== null && this.isEligible() && this.isVisible()
  }

  private isCurrent(generation: number, identity: string | null): boolean {
    return this.canPoll() && this.generation === generation && this.identity === identity
  }
}

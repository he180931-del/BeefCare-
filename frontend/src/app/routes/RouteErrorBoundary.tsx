import { Component, type ErrorInfo, type ReactNode } from 'react'
import { Button, ErrorBlock } from '../../shared/ui'

interface Props {
  children: ReactNode
}

interface State {
  hasError: boolean
}

/**
 * Prevents chunk-load failures or uncaught route render errors from leaving a blank white screen.
 */
export class RouteErrorBoundary extends Component<Props, State> {
  state: State = { hasError: false }

  static getDerivedStateFromError(): State {
    return { hasError: true }
  }

  componentDidCatch(_error: Error, _info: ErrorInfo) {
    // React captures the error state above; keep console free of duplicate noisy formatting.
  }

  private reload = () => {
    this.setState({ hasError: false })
    window.location.reload()
  }

  render() {
    if (this.state.hasError) {
      return (
        <main className="mx-auto flex min-h-screen max-w-[560px] flex-col justify-center gap-4 px-4">
          <ErrorBlock
            variant="panel"
            message="Không thể tải trang này. Vui lòng kiểm tra kết nối mạng và thử tải lại."
            onRetry={this.reload}
          />
          <div className="text-center">
            <Button variant="link" onClick={() => { this.setState({ hasError: false }); window.location.assign('/') }}>
              Về trang chủ
            </Button>
          </div>
        </main>
      )
    }
    return this.props.children
  }
}

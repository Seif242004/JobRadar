import { Component, type ErrorInfo, type ReactNode } from 'react';
import { ErrorState } from '@/components/ui/ErrorState';

interface Props {
  children: ReactNode;
  /** Changing the key (e.g. the route path) clears a previous error. */
  resetKey?: string;
}
interface State {
  error: unknown;
}

/** Contains a render failure to one region (a page body), keeping the navigation usable. */
export class ErrorBoundary extends Component<Props, State> {
  override state: State = { error: null };

  static getDerivedStateFromError(error: unknown): State {
    return { error };
  }

  override componentDidUpdate(prev: Props) {
    if (prev.resetKey !== this.props.resetKey && this.state.error) this.setState({ error: null });
  }

  override componentDidCatch(error: unknown, info: ErrorInfo) {
    console.error('[ui] render failed', error, info.componentStack);
  }

  override render() {
    if (this.state.error) {
      return (
        <div className="p-6">
          <ErrorState
            error={this.state.error}
            onRetry={() => {
              this.setState({ error: null });
            }}
          />
        </div>
      );
    }
    return this.props.children;
  }
}

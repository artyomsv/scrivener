import { Component, type ReactNode } from "react";
import { type ErrorTrace, traceOf } from "../errorTrace";

export interface ErrorBoundaryProps {
  children: ReactNode;
  /** Stands in the place of the children after an error. "tryAgain" shows them again. */
  fallback: (trace: ErrorTrace, tryAgain: () => void) => ReactNode;
}

interface State {
  trace: ErrorTrace | null;
}

/** Keeps the trace, never the error itself. React knows no hook for this, so it is a class. */
export class ErrorBoundary extends Component<ErrorBoundaryProps, State> {
  override state: State = { trace: null };

  static getDerivedStateFromError(error: unknown): State {
    return { trace: traceOf(error) };
  }

  private readonly tryAgain = (): void => {
    this.setState({ trace: null });
  };

  override render(): ReactNode {
    const { trace } = this.state;
    const { children, fallback } = this.props;
    return trace === null ? children : fallback(trace, this.tryAgain);
  }
}

import React from "react";

/**
 * 通用错误边界：隔离页面级或重型弹窗/图表组件运行时异常，避免单点报错导致整个应用白屏。
 */
export class ErrorBoundary extends React.Component {
  constructor(props) {
    super(props);
    this.state = { hasError: false, error: null, componentStack: "" };
  }

  static getDerivedStateFromError(error) {
    return { hasError: true, error };
  }

  componentDidCatch(error, info) {
    this.setState({ componentStack: info?.componentStack ?? "" });
    if (typeof this.props.onError === "function") {
      this.props.onError(error, info);
    }
  }

  componentDidUpdate(prevProps) {
    if (
      this.state.hasError &&
      this.props.resetKey !== undefined &&
      prevProps.resetKey !== this.props.resetKey
    ) {
      this.setState({ hasError: false, error: null, componentStack: "" });
    }
  }

  handleRetry = () => {
    this.setState({ hasError: false, error: null, componentStack: "" });
    if (typeof this.props.onRetry === "function") {
      this.props.onRetry();
    }
  };

  handleGoHome = () => {
    this.setState({ hasError: false, error: null, componentStack: "" });
    window.location.hash = "messages";
  };

  render() {
    if (!this.state.hasError) {
      return this.props.children;
    }

    const { error, componentStack } = this.state;
    const title = this.props.title || "当前视图渲染异常";
    const compact = Boolean(this.props.compact);

    return (
      <section
        className={`error-boundary-card${compact ? " is-compact" : ""}`}
        role="alert"
      >
        <div className="error-boundary-head">
          <span className="error-boundary-badge">异常保护</span>
          <h3>{title}</h3>
        </div>
        <p className="error-boundary-desc">
          检测到前端运行时错误，已自动隔离故障区域，侧栏与其他页面仍可正常使用。
        </p>
        {error?.message && (
          <pre className="error-boundary-message">
            {String(error.message)}
            {componentStack ? `\n${componentStack.trim().slice(0, 600)}` : ""}
          </pre>
        )}
        <div className="error-boundary-actions">
          <button type="button" onClick={this.handleRetry}>
            重新渲染
          </button>
          {!compact && (
            <button
              type="button"
              className="ghost"
              onClick={this.handleGoHome}
            >
              返回报文查询
            </button>
          )}
        </div>
      </section>
    );
  }
}

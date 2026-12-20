import { useCallback, useRef, useState } from "react";

/**
 * 全局确认/表单弹窗状态机（供业务操作二次确认与参数输入复用）。
 */
export function useSystemDialog() {
  const [dialog, setDialog] = useState(null);
  const dialogResolveRef = useRef(null);

  const requestDialog = useCallback(
    (config) =>
      new Promise((resolve) => {
        if (dialogResolveRef.current) {
          const previousResolve = dialogResolveRef.current;
          dialogResolveRef.current = null;
          previousResolve(null);
        }
        dialogResolveRef.current = resolve;
        setDialog(config);
      }),
    [],
  );

  const closeDialog = useCallback((result) => {
    const resolve = dialogResolveRef.current;
    dialogResolveRef.current = null;
    setDialog(null);
    if (resolve) resolve(result);
  }, []);

  const handleDialogCancel = useCallback(() => closeDialog(null), [closeDialog]);
  const handleDialogConfirm = useCallback(
    (values) => closeDialog(values),
    [closeDialog],
  );

  const askConfirm = useCallback(
    async (config) =>
      Boolean(await requestDialog({ ...config, fields: config.fields ?? [] })),
    [requestDialog],
  );

  const askForm = useCallback(
    (config) => requestDialog({ ...config, fields: config.fields ?? [] }),
    [requestDialog],
  );

  return {
    dialog,
    askConfirm,
    askForm,
    closeDialog,
    handleDialogCancel,
    handleDialogConfirm,
  };
}

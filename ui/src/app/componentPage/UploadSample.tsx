import { type ReactElement, useState } from "react";
import type { PublicLimits } from "../../api/generated";
import { Button } from "../../design/primitives/Button";
import { UploadPanel } from "../../features/documents/UploadPanel";

// The panel sends real calls, and e2e/component-page/uploadPanel.spec.ts answers them.

const LIMITS: PublicLimits = {
  fileBytes: 50_000_000,
  filePages: 200,
  filesPerUpload: 100,
  idleSeconds: 1,
  parallelUploads: 3,
  totalSeconds: 1,
  warningSeconds: 1,
};

function UploadSample(): ReactElement {
  const [isOpen, setOpen] = useState(false);
  return (
    <main>
      {/* axe wants a title, and the pages of the app bring their own. */}
      <title>TEST documents</title>
      <h1>TEST documents</h1>
      <Button
        onPress={() => {
          setOpen(true);
        }}
      >
        Open the upload panel
      </Button>
      <UploadPanel
        isOpen={isOpen}
        onClose={() => {
          setOpen(false);
        }}
        limits={LIMITS}
        loginMark="TEST-mark"
      />
    </main>
  );
}

/** Undefined: the address names another sample. */
export function uploadSample(hash: string): ReactElement | undefined {
  return hash === "#upload" ? <UploadSample /> : undefined;
}

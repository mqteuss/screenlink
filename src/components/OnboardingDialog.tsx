import { memo, useEffect, useRef, useState } from 'react';
import { BrandMark, Icon, MotionIcon, type IconName } from './Icons';
import './OnboardingDialog.css';
import { SelectionInk } from './SelectionInk';

export const ONBOARDING_STEPS: Array<{ icon: IconName; eyebrow: string; title: string; description: string; points: string[] }> = [
  {
    icon: 'chat',
    eyebrow: 'Mensagens',
    title: 'Conversas salvas neste dispositivo',
    description: 'Use a barra lateral para abrir amigos e conversas diretas. O histórico fica salvo em SQLite local, com fotos, vídeos e áudios sob demanda.',
    points: ['Histórico local em SQLite neste computador', 'Fotos, vídeos e áudios carregados sob demanda']
  },
  {
    icon: 'phone',
    eyebrow: 'Chamadas',
    title: 'Crie ou entre com um clique',
    description: 'Na tela Chamadas, use o botão + no canto inferior direito para iniciar uma Nova chamada ou entrar por Código ou link.',
    points: ['Nova chamada ou código pelo botão +', 'Código, link e QR ficam na barra superior da sala']
  },
  {
    icon: 'screen',
    eyebrow: 'Na chamada',
    title: 'Microfone e tela independentes',
    description: 'A barra flutuante inferior controla microfone e tela de forma independente. Clique em uma tela para focar e volte para todas quando quiser.',
    points: ['Parar de compartilhar não encerra a chamada', 'Clique em uma tela para focar ou ver todas']
  }
];

const OnboardingPreview = memo(function OnboardingPreview({ step, desktopActions }: { step: number; desktopActions: boolean }) {
  return (
    <div className={`onboarding-preview is-step-${step}`} aria-hidden="true">
      <div className="onboarding-preview-app">
        <header className="preview-topbar">
          <div className="preview-brand"><BrandMark /><i /></div>
          {step === 2 && <div className="preview-room-chip"><span>AB12CD</span><b /></div>}
          <div className="preview-topbar-actions">
            <span className={step === 2 ? 'is-active' : ''} />
            <span />
            <span className="is-avatar" />
          </div>
        </header>
        <div className="preview-workspace">
          {step === 0 && (
            <div className="preview-dm-layout">
              <aside className="preview-sidebar">
                <div className="preview-sidebar-row is-active"><span /><i /></div>
                <div className="preview-sidebar-row"><span /><i /></div>
                <div className="preview-sidebar-row"><span /><i /></div>
              </aside>
              <section className="preview-dm-thread">
                <div className="preview-bubble is-in" />
                <div className="preview-bubble is-out" />
                <div className="preview-bubble is-in is-media" />
                <div className="preview-dm-composer"><i /><b /></div>
              </section>
            </div>
          )}
          {step === 1 && (
            <section className="preview-stage preview-calls-stage">
              <div className="preview-calls-center">
                <div className="preview-brand-tile"><BrandMark /></div>
                <strong>Chamadas</strong>
                {desktopActions && (
                  <div className="preview-call-actions"><span>Nova chamada</span><span>Código ou link</span></div>
                )}
                <span className="preview-preset-chip">1080p · 60 FPS</span>
              </div>
              {!desktopActions && <div className="preview-fab-stack">
                <div className="preview-fab-item"><span>Código ou link</span><b><Icon name="link" /></b></div>
                <div className="preview-fab-item"><span>Nova chamada</span><b className="is-primary"><Icon name="phone" /></b></div>
                <div className="preview-fab-main"><Icon name="plus" /></div>
              </div>}
            </section>
          )}
          {step === 2 && (
            <section className="preview-stage">
              <div className="preview-screen-focus">
                <div className="preview-main-screen">
                  <span />
                  <strong>Tela de Ana</strong>
                  <i><Icon name="expand" /></i>
                </div>
                <div className="preview-screen-list">
                  <span className="preview-all-screens"><Icon name="grid" />Todas</span>
                  <div><span /><strong>Bruno</strong></div>
                  <div><span /><strong>Você</strong></div>
                </div>
              </div>
              <div className="preview-dock">
                <span><Icon name="volume" /></span>
                <span className="is-highlighted"><Icon name="microphone" /></span>
                <span className="is-highlighted"><Icon name="screen" /></span>
                <span><Icon name="more" /></span>
              </div>
            </section>
          )}
        </div>
      </div>
    </div>
  );
});

export interface OnboardingDialogProps {
  desktopActions: boolean;
  open: boolean;
  className: string;
  step: number;
  onStepChange: (next: number | ((current: number) => number)) => void;
  onFinish: () => void;
}

const OnboardingDialog = memo(function OnboardingDialog({
  desktopActions,
  open,
  className,
  step,
  onStepChange,
  onFinish
}: OnboardingDialogProps) {
  const dialogRef = useRef<HTMLElement>(null);
  const previousFocusRef = useRef<HTMLElement | null>(null);
  const [lastStep, setLastStep] = useState({ step, direction: 1 });
  const direction = step === lastStep.step ? lastStep.direction : step > lastStep.step ? 1 : -1;
  if (lastStep.step !== step) setLastStep({ step, direction });
  const onboarding = desktopActions && step === 1 ? {
    ...ONBOARDING_STEPS[1],
    description: 'Em Chamadas, selecione Nova chamada para criar uma sala. Se recebeu um convite, escolha Código ou link.',
    points: ['Você pode participar como convidado', 'Convide outras pessoas pela barra superior da sala']
  } : ONBOARDING_STEPS[step] ?? ONBOARDING_STEPS[0];

  useEffect(() => {
    if (!open) return undefined;
    const active = document.activeElement;
    if (active instanceof HTMLElement && !dialogRef.current?.contains(active)) {
      previousFocusRef.current = active;
    }

    const handleTutorialKeys = (event: KeyboardEvent) => {
      if (event.defaultPrevented) return;
      if (event.key === 'Escape') {
        event.preventDefault();
        onFinish();
        return;
      }
      if (event.key === 'ArrowRight') onStepChange(current => Math.min(ONBOARDING_STEPS.length - 1, current + 1));
      if (event.key === 'ArrowLeft') onStepChange(current => Math.max(0, current - 1));
      if (event.key !== 'Tab') return;
      const dialog = dialogRef.current;
      if (!dialog) return;
      const focusable = [...dialog.querySelectorAll<HTMLElement>('button:not(:disabled), [href], input:not(:disabled), [tabindex]:not([tabindex="-1"])')];
      if (!focusable.length) return;
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      const currentActive = document.activeElement;
      if (!dialog.contains(currentActive)) {
        event.preventDefault();
        (event.shiftKey ? last : first).focus({ preventScroll: true });
      } else if (event.shiftKey && (currentActive === first || currentActive === dialog)) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && currentActive === last) {
        event.preventDefault();
        first.focus();
      }
    };
    const focusFrame = window.requestAnimationFrame(() => dialogRef.current?.focus({ preventScroll: true }));
    document.addEventListener('keydown', handleTutorialKeys);
    return () => {
      window.cancelAnimationFrame(focusFrame);
      document.removeEventListener('keydown', handleTutorialKeys);
      const restoreTarget = previousFocusRef.current;
      previousFocusRef.current = null;
      if (restoreTarget && restoreTarget.isConnected) {
        window.requestAnimationFrame(() => {
          if (restoreTarget.isConnected) restoreTarget.focus({ preventScroll: true });
        });
      }
    };
  }, [onFinish, onStepChange, open]);

  return (
    <div className={`onboarding-backdrop motion-overlay ${className}`} role="presentation" inert={!open}>
      <section
        ref={dialogRef}
        className={`onboarding-dialog t-modal ${className}`}
        data-step-direction={direction > 0 ? 'forward' : 'backward'}
        role="dialog"
        aria-modal="true"
        aria-labelledby="onboarding-title"
        aria-describedby="onboarding-description"
        tabIndex={-1}
      >
        <header>
          <div className="onboarding-brand"><BrandMark /><span>Guia rápido</span></div>
          <span className="onboarding-counter">{String(step + 1).padStart(2, '0')} / {String(ONBOARDING_STEPS.length).padStart(2, '0')}</span>
          <button type="button" onClick={onFinish} aria-label="Fechar tutorial"><Icon name="close" /></button>
        </header>
        <OnboardingPreview step={step} desktopActions={desktopActions} key={`preview-${step}`} />
        <div className="onboarding-content" key={`copy-${step}`}>
          <div className="onboarding-step-label"><Icon name={onboarding.icon} /><span>{onboarding.eyebrow}</span></div>
          <h2 id="onboarding-title">{onboarding.title}</h2>
          <p id="onboarding-description">{onboarding.description}</p>
          <div className="onboarding-notes">{onboarding.points.map(point => <span key={point}><Icon name="check" />{point}</span>)}</div>
        </div>
        <nav className="onboarding-progress sl-glass-selection" aria-label="Progresso do tutorial">
          <SelectionInk selection={String(step)} selector='[aria-current="step"]' />
          {ONBOARDING_STEPS.map((item, index) => (
            <button
              key={item.title}
              className={index === step ? 'is-current' : index < step ? 'is-complete' : ''}
              type="button"
              onClick={() => onStepChange(index)}
              aria-label={`Ir para etapa ${index + 1}`}
              aria-current={index === step ? 'step' : undefined}
            >
              <span>{index + 1}</span>
            </button>
          ))}
        </nav>
        <footer>
          <button className="onboarding-skip" type="button" onClick={onFinish}>Pular</button>
          <div>
            <button type="button" onClick={() => onStepChange(current => Math.max(0, current - 1))} disabled={step === 0}>Anterior</button>
            <button
              className="is-primary"
              type="button"
              onClick={() => step === ONBOARDING_STEPS.length - 1 ? onFinish() : onStepChange(current => current + 1)}
            >
              {step === ONBOARDING_STEPS.length - 1 ? 'Abrir ScreenLink' : 'Próximo'}
              <MotionIcon active={step === ONBOARDING_STEPS.length - 1} activeIcon="check" inactiveIcon="chevron" />
            </button>
          </div>
        </footer>
      </section>
    </div>
  );
});

export default OnboardingDialog;

import { memo } from 'react';
import { Icon } from './Icons';

type HomeSection = 'conversations' | 'calls';

export const HomeNavigation = memo(function HomeNavigation({
  activeSection,
  unreadCount,
  onConversations,
  onCalls
}: {
  activeSection: HomeSection;
  unreadCount: number;
  onConversations: () => void;
  onCalls: () => void;
}) {
  const conversationLabel = unreadCount > 0
    ? 'Conversas, ' + unreadCount + (unreadCount === 1 ? ' não lida' : ' não lidas')
    : 'Conversas';

  return (
    <nav className="sl-home-nav" aria-label="Navegação principal">
      <div className="sl-home-nav-track" data-section={activeSection}>
        <span className="sl-home-nav-pill" aria-hidden="true" />
        <button
          className="sl-home-nav-button"
          type="button"
          aria-current={activeSection === 'conversations' ? 'page' : undefined}
          aria-label={conversationLabel}
          onClick={onConversations}
        >
          <span className="sl-home-nav-icon" aria-hidden="true">
            <Icon name="chat" />
            {unreadCount > 0 && <span className="sl-home-nav-count">{unreadCount > 99 ? '99+' : unreadCount}</span>}
          </span>
          <span>Conversas</span>
        </button>
        <button
          className="sl-home-nav-button"
          type="button"
          aria-current={activeSection === 'calls' ? 'page' : undefined}
          onClick={onCalls}
        >
          <span className="sl-home-nav-icon" aria-hidden="true"><Icon name="phone" /></span>
          <span>Chamadas</span>
        </button>
      </div>
    </nav>
  );
});

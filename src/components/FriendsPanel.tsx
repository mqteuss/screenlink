import { PasswordField } from './PasswordField';
import { useState, type FormEvent } from 'react';
import { Avatar } from './Avatar';
import { Icon, MotionIcon } from './Icons';
import { SelectionInk } from './SelectionInk';
import {
  normalizeUsername,
  type CloudProfile,
  type FriendsSnapshot,
  type IncomingRoomInvite
} from '../supabaseClient';

export function FriendsPanel({
  signedIn,
  cloudProfile,
  snapshot,
  inRoom,
  invitedFriendIds,
  authBusy,
  authError,
  authNotice,
  embedded = false,
  onSignIn,
  onSignUp,
  onSignOut,
  onSendFriendRequest,
  onAcceptRequest,
  onRemoveFriendship,
  onInviteFriend,
  onCopyUsername,
  copiedUsername
}: {
  signedIn: boolean;
  cloudProfile: CloudProfile | null;
  snapshot: FriendsSnapshot;
  inRoom: boolean;
  invitedFriendIds: Set<string>;
  authBusy: boolean;
  authError: string;
  authNotice: string;
  embedded?: boolean;
  onSignIn: (email: string, password: string) => Promise<void>;
  onSignUp: (email: string, password: string, username: string) => Promise<void>;
  onSignOut: () => Promise<void>;
  onSendFriendRequest: (username: string) => Promise<{ ok: boolean; message: string }>;
  onAcceptRequest: (friendshipId: string) => Promise<void>;
  onRemoveFriendship: (friendshipId: string) => Promise<void>;
  onInviteFriend: (friendId: string) => Promise<void>;
  onCopyUsername: (username: string) => void;
  copiedUsername: boolean;
}) {
  const [authTab, setAuthTab] = useState<'signin' | 'signup'>('signin');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [username, setUsername] = useState('');
  const [friendQuery, setFriendQuery] = useState('');
  const [requestFeedback, setRequestFeedback] = useState<{ ok: boolean; text: string } | null>(null);
  const [addingFriend, setAddingFriend] = useState(false);

  const handleAuthSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (authTab === 'signin') {
      await onSignIn(email, password);
    } else {
      await onSignUp(email, password, username);
    }
  };

  const handleAddFriend = async (event: FormEvent) => {
    event.preventDefault();
    if (!friendQuery.trim() || addingFriend) return;
    setAddingFriend(true);
    setRequestFeedback(null);
    const result = await onSendFriendRequest(friendQuery);
    setAddingFriend(false);
    setRequestFeedback({ ok: result.ok, text: result.message });
    if (result.ok) setFriendQuery('');
  };

  const onlineFriends = snapshot.friends.filter(friend => friend.online);
  const offlineFriends = snapshot.friends.filter(friend => !friend.online);

  if (!signedIn) {
    return (
      <section className={`sl-friends-section ${embedded ? 'is-embedded' : 'panel-section'}`}>
        {!embedded && (
          <div className="section-heading">
            <h3>Amigos</h3>
            <small>Convide com 1 clique</small>
          </div>
        )}
        <p className="sl-friends-intro">
          Entre ou crie uma conta para adicionar amigos por <code>@usuario</code> e iniciar chamadas com um clique.
        </p>
        <div className="sl-auth-tabs sl-glass-selection" role="tablist" aria-label="Conta">
          <SelectionInk selection={authTab} />
          <button
            type="button"
            role="tab"
            aria-selected={authTab === 'signin'}
            className={authTab === 'signin' ? 'is-active' : ''}
            onClick={() => setAuthTab('signin')}
          >
            Entrar
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={authTab === 'signup'}
            className={authTab === 'signup' ? 'is-active' : ''}
            onClick={() => setAuthTab('signup')}
          >
            Criar conta
          </button>
        </div>
        <form className="sl-auth-form" onSubmit={event => void handleAuthSubmit(event)}>
          {authTab === 'signup' && (
            <label className="sl-field sl-auth-extra-field">
              <span>@usuario</span>
              <input
                type="text"
                value={username}
                onChange={e => setUsername(normalizeUsername(e.target.value))}
                placeholder="ex.: mateus.silva"
                autoComplete="username"
                maxLength={24}
                required
              />
            </label>
          )}
          <label className="sl-field">
            <span>E-mail</span>
            <input
              type="email"
              value={email}
              onChange={e => setEmail(e.target.value)}
              placeholder="voce@email.com"
              autoComplete="email"
              required
            />
          </label>
          <PasswordField key={authTab} className="sl-field" value={password} onChange={setPassword} creating={authTab === 'signup'} />
          {authError && <p className="sl-auth-error" role="alert">{authError}</p>}
          {authNotice && <p className="sl-auth-notice" role="status">{authNotice}</p>}
          <button className="sl-auth-submit" type="submit" disabled={authBusy} aria-busy={authBusy}>
            {authBusy ? 'Aguarde…' : authTab === 'signin' ? 'Entrar na conta' : 'Criar conta'}
          </button>
        </form>
      </section>
    );
  }

  const renderFriendRow = (friend: FriendsSnapshot['friends'][number]) => {
    const invited = invitedFriendIds.has(friend.profile.id);
    return (
      <div className="sl-friend-row" key={friend.friendshipId}>
        <Avatar
          avatar={friend.profile.avatar}
          name={friend.profile.display_name}
          online={friend.online}
          size="small"
        />
        <div className="sl-friend-meta">
          <strong>{friend.profile.display_name}</strong>
          <small>
            @{friend.profile.username} · {friend.online ? 'Online' : 'Offline'}
          </small>
        </div>
        <div className="sl-friend-actions">
          <button
            type="button"
            className={`sl-btn-primary-xs ${!friend.online ? 'is-offline-action' : ''} ${invited ? 'is-invited' : ''}`}
            disabled={invited}
            onClick={() => void onInviteFriend(friend.profile.id)}
          >
            {invited && <span className="sl-friend-invite-check" aria-hidden="true"><Icon name="check" /></span>}
            {invited ? 'Enviado' : inRoom ? 'Convidar' : 'Chamar'}
          </button>
          <button
            type="button"
            className="sl-btn-ghost-xs sl-btn-remove-xs"
            title="Remover amigo"
            aria-label={`Remover ${friend.profile.display_name}`}
            onClick={() => void onRemoveFriendship(friend.friendshipId)}
          >
            <Icon name="close" />
          </button>
        </div>
      </div>
    );
  };

  return (
    <section className={`sl-friends-section ${embedded ? 'is-embedded' : 'panel-section'}`}>
      {!embedded && (
        <div className="section-heading">
          <h3>Amigos</h3>
          <small>{onlineFriends.length} online</small>
        </div>
      )}

      {cloudProfile && (
        <div className="sl-account-bar">
          <button
            type="button"
            className={`sl-handle-pill ${copiedUsername ? 'is-copied' : ''}`}
            onClick={() => onCopyUsername(cloudProfile.username)}
            title="Copiar seu @usuario"
          >
            <span>@{cloudProfile.username}</span>
            <MotionIcon active={copiedUsername} activeIcon="check" inactiveIcon="copy" />
          </button>
          <button type="button" className="sl-signout-link" onClick={() => void onSignOut()}>
            Sair
          </button>
        </div>
      )}

      <form className="sl-add-friend-form" onSubmit={event => void handleAddFriend(event)}>
        <input
          type="text"
          value={friendQuery}
          onChange={e => {
            setFriendQuery(e.target.value);
            if (requestFeedback) setRequestFeedback(null);
          }}
          placeholder="Adicionar por @usuario"
          aria-label="Adicionar amigo por @usuario"
          autoCapitalize="none"
          spellCheck={false}
          maxLength={25}
        />
        <button type="submit" disabled={!friendQuery.trim() || addingFriend} aria-busy={addingFriend}>
          {addingFriend ? '…' : 'Adicionar'}
        </button>
      </form>
      {requestFeedback && (
        <p className={requestFeedback.ok ? 'sl-auth-notice' : 'sl-auth-error'} role="status">
          {requestFeedback.text}
        </p>
      )}

      {snapshot.incomingRequests.length > 0 && (
        <div className="sl-friend-group">
          <span className="sl-friend-group-label">Pedidos recebidos ({snapshot.incomingRequests.length})</span>
          {snapshot.incomingRequests.map(req => (
            <div className="sl-friend-row" key={req.friendshipId}>
              <Avatar avatar={req.profile.avatar} name={req.profile.display_name} size="small" />
              <div className="sl-friend-meta">
                <strong>{req.profile.display_name}</strong>
                <small>@{req.profile.username}</small>
              </div>
              <div className="sl-friend-actions">
                <button
                  type="button"
                  className="sl-btn-primary-xs"
                  onClick={() => void onAcceptRequest(req.friendshipId)}
                >
                  Aceitar
                </button>
                <button
                  type="button"
                  className="sl-btn-ghost-xs"
                  aria-label="Recusar pedido"
                  onClick={() => void onRemoveFriendship(req.friendshipId)}
                >
                  <Icon name="close" />
                </button>
              </div>
            </div>
          ))}
        </div>
      )}

      {snapshot.friends.length === 0 ? (
        <div className="sl-friends-empty-card">
          <span className="chat-empty-icon" aria-hidden="true">
            <Icon name="userPlus" />
          </span>
          <strong>Nenhum amigo adicionado</strong>
          <small>Digite o @usuario acima para chamar sem precisar enviar código ou link.</small>
        </div>
      ) : (
        <>
          {onlineFriends.length > 0 && (
            <div className="sl-friend-group">
              <span className="sl-friend-group-label">Online · {onlineFriends.length}</span>
              {onlineFriends.map(renderFriendRow)}
            </div>
          )}
          {offlineFriends.length > 0 && (
            <div className="sl-friend-group">
              <span className="sl-friend-group-label">Offline · {offlineFriends.length}</span>
              {offlineFriends.map(renderFriendRow)}
            </div>
          )}
        </>
      )}

      {snapshot.outgoingRequests.length > 0 && (
        <div className="sl-friend-group">
          <span className="sl-friend-group-label">Pedidos enviados ({snapshot.outgoingRequests.length})</span>
          {snapshot.outgoingRequests.map(req => (
            <div className="sl-friend-row" key={req.friendshipId}>
              <Avatar avatar={req.profile.avatar} name={req.profile.display_name} size="small" />
              <div className="sl-friend-meta">
                <strong>{req.profile.display_name}</strong>
                <small>@{req.profile.username} · Pendente</small>
              </div>
              <button
                type="button"
                className="sl-btn-ghost-xs"
                onClick={() => void onRemoveFriendship(req.friendshipId)}
              >
                Cancelar
              </button>
            </div>
          ))}
        </div>
      )}
    </section>
  );
}

export function IncomingInviteBanner({
  invite,
  onAccept,
  onDecline
}: {
  invite: IncomingRoomInvite;
  onAccept: (invite: IncomingRoomInvite) => void;
  onDecline: (invite: IncomingRoomInvite) => void;
}) {
  const name = invite.senderProfile?.display_name || 'Um amigo';
  const handle = invite.senderProfile?.username ? `@${invite.senderProfile.username}` : '';
  return (
    <aside className="sl-invite-toast" role="alert" aria-live="assertive">
      <Avatar avatar={invite.senderProfile?.avatar || 'orbit'} name={name} online size="small" />
      <div className="sl-invite-toast-copy">
        <strong>{name} {handle && <small>{handle}</small>}</strong>
        <span>Convidou você para uma chamada</span>
      </div>
      <div className="sl-invite-toast-actions">
        <button type="button" className="sl-btn-ghost-xs" onClick={() => onDecline(invite)}>
          Recusar
        </button>
        <button type="button" className="sl-btn-primary-xs" onClick={() => onAccept(invite)}>
          Entrar
        </button>
      </div>
    </aside>
  );
}

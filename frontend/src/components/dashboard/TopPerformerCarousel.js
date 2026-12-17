import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { API_BASE } from '../../utils/api';
import './TopPerformerCarousel.css';

const FALLBACK_GIF = 'https://media.giphy.com/media/26tOZbfHHHJB92VU4/giphy.gif';

const resolveMediaUrl = (url, fallback = '') => {
  if (!url) return fallback;
  const cleanUrl = url.split('#')[0];
  if (cleanUrl.startsWith('http') || cleanUrl.startsWith('data:') || cleanUrl.startsWith('/static')) {
    return cleanUrl;
  }
  return `${API_BASE}${cleanUrl}`;
};

const TopPerformerCarousel = ({ settings, performers = [], onPhotoClick }) => {
  const [navigation, setNavigation] = useState({ index: 0, previous: null, direction: 1 });

  const slides = useMemo(() => {
    if (Array.isArray(settings?.entries) && settings.entries.length > 0) {
      return settings.entries.map(entry => ({
        id: entry.id || entry.userId || `${entry.name}-${entry.criteria}`,
        userId: entry.userId || '',
        userCode: entry.userCode || '',
        name: entry.name || 'Employee Name',
        role: entry.role || entry.userCode || '',
        criteria: entry.criteria || settings?.criteria || 'Monthly',
        purpose: entry.purpose || settings?.purpose || '',
        photoUrl: entry.photoUrl || '',
        gifUrl: entry.gifUrl || settings?.gifUrl || '',
        emoji: entry.emoji || '⭐',
      }));
    }

    const list = Array.isArray(performers) ? performers.filter(Boolean) : [];
    if (list.length > 0) {
      return list.map(person => ({
        id: person.id || person.userId || person.email || person.fullName,
        userId: person.id || person.userId || '',
        userCode: person.userCode || '',
        name: person.fullName || person.name || person.userCode || settings?.name || 'Employee Name',
        role: person.role || person.userCode || '',
        criteria: settings?.criteria || 'Monthly',
        purpose: settings?.purpose || '',
        photoUrl: person.profilePhotoUrl || person.photoUrl || settings?.photoUrl || '',
        gifUrl: settings?.gifUrl || '',
        emoji: settings?.emoji || '⭐',
      }));
    }

    if (!settings?.name) return [];
    return [{
      id: settings.name,
      userId: settings.userId || '',
      userCode: settings.userCode || '',
      name: settings.name,
      role: '',
      criteria: settings.criteria || 'Monthly',
      purpose: settings.purpose || '',
      photoUrl: settings.photoUrl || '',
      gifUrl: settings.gifUrl || '',
      emoji: settings.emoji || '⭐',
    }];
  }, [performers, settings]);

  const totalSlides = slides.length;
  const hasMultiple = totalSlides > 1;
  const activeIndex = navigation.index < totalSlides ? navigation.index : 0;
  const activeSlide = slides[activeIndex];
  const outgoingSlide = navigation.previous === null ? null : slides[navigation.previous];
  const transitioning = Boolean(outgoingSlide && navigation.previous !== activeIndex);

  // Reset a transition safely when Settings adds or removes performer cards.
  useEffect(() => {
    setNavigation(current => ({ ...current, index: current.index < totalSlides ? current.index : 0, previous: null }));
  }, [totalSlides]);

  const move = useCallback(step => {
    if (totalSlides < 2) return;
    setNavigation(current => {
      if (current.previous !== null) return current;
      const index = current.index < totalSlides ? current.index : 0;
      return {
        index: (index + step + totalSlides) % totalSlides,
        previous: index,
        direction: step < 0 ? -1 : 1,
      };
    });
  }, [totalSlides]);

  const finishTransition = useCallback(() => {
    setNavigation(current => current.previous === null ? current : { ...current, previous: null });
  }, []);

  useEffect(() => {
    if (!transitioning) return undefined;
    // Animation-end normally settles the transition; this is a safety net.
    const timer = setTimeout(finishTransition, 1100);
    return () => clearTimeout(timer);
  }, [transitioning, finishTransition]);

  useEffect(() => {
    if (!hasMultiple || !settings?.enableTopPerformerBanner || transitioning) return undefined;
    const timer = setTimeout(() => move(1), 10000);
    return () => clearTimeout(timer);
  }, [hasMultiple, settings?.enableTopPerformerBanner, transitioning, activeIndex, move]);

  if (!settings?.enableTopPerformerBanner || !activeSlide) return null;

  return (
    <div className={`top-performer-card-viewport${transitioning ? ' is-coverflow' : ''}${hasMultiple ? ' has-multiple' : ''}`}
      style={{
        '--performer-out-x': navigation.direction > 0 ? '-75%' : '75%',
        '--performer-out-rotate': navigation.direction > 0 ? '50deg' : '-50deg',
        '--performer-in-x': navigation.direction > 0 ? '85%' : '-85%',
        '--performer-in-rotate': navigation.direction > 0 ? '-50deg' : '50deg',
      }}
      role="region" aria-label="Top performers">
      <div className="top-performer-track" aria-live="off">
        {transitioning && (
          <PerformerCard key={navigation.previous} slide={outgoingSlide} index={navigation.previous}
            total={totalSlides} motion="performer-outgoing" onPhotoClick={onPhotoClick} />
        )}
        <PerformerCard key={activeIndex} slide={activeSlide} index={activeIndex} total={totalSlides}
          motion={transitioning ? 'performer-incoming' : ''} onPhotoClick={onPhotoClick}
          onAnimationEnd={finishTransition} />
      </div>
      {hasMultiple && (
        <>
          <button type="button" className="top-performer-nav top-performer-nav-left"
            onClick={() => move(-1)} disabled={transitioning} aria-label="Previous top performer" title="Previous">
            <svg width="12" height="16" viewBox="0 0 12 16" aria-hidden="true"><path fill="currentColor" d="M2 8 10 1v14z"/></svg>
          </button>
          <button type="button" className="top-performer-nav top-performer-nav-right"
            onClick={() => move(1)} disabled={transitioning} aria-label="Next top performer" title="Next">
            <svg width="12" height="16" viewBox="0 0 12 16" aria-hidden="true"><path fill="currentColor" d="M10 8 2 1v14z"/></svg>
          </button>
        </>
      )}
    </div>
  );
};

const PerformerCard = ({ slide: activeSlide, index: activeIndex, total: totalSlides, motion, onPhotoClick, onAnimationEnd }) => {
  const [photoError, setPhotoError] = useState(false);
  const hasMultiple = totalSlides > 1;
  const outgoing = motion === 'performer-outgoing';
  useEffect(() => { setPhotoError(false); }, [activeSlide.id, activeSlide.photoUrl]);
  const photoSrc = resolveMediaUrl(activeSlide.photoUrl);
  const gifSrc = activeSlide.gifUrl
    ? (activeSlide.gifUrl.startsWith('http') || activeSlide.gifUrl.startsWith('data:') || activeSlide.gifUrl.startsWith('/static')
      ? activeSlide.gifUrl
      : FALLBACK_GIF)
    : '';

  return (
    <div className={`top-performer-card top-performer-slide ${motion}`} aria-hidden={outgoing ? true : undefined}
      onAnimationEnd={event => {
        if (event.target === event.currentTarget && motion === 'performer-incoming' && ['adt-performer-coverflow-incoming', 'adt-performer-fade-incoming'].includes(event.animationName)) onAnimationEnd?.();
      }}>
      <div className="top-performer-motion">
      <div className="top-performer-header top-performer-centered-header">
        <div className="top-performer-tag">
          <span className="trophy-icon" aria-hidden="true">🏆</span>
          <span className="top-performer-tag-text">
            <span className="top-performer-tag-title">Top Performer</span>
            <span className="top-performer-tag-criteria">{activeSlide.criteria || 'Monthly'}</span>
          </span>
          <span className="trophy-icon medal-icon-right" aria-hidden="true">🎖️</span>
        </div>
        {hasMultiple && (
          <div className="top-performer-slide-count">
            {activeIndex + 1}/{totalSlides}
          </div>
        )}
      </div>

      <div className="top-performer-body top-performer-carousel-body">


        <div className="top-performer-profile-panel">
          <div className="top-performer-avatar-wrapper">
            {photoSrc && !photoError ? (
              <img
                src={photoSrc}
                alt={activeSlide.name}
                className="top-performer-avatar"
                onError={() => setPhotoError(true)}
                onClick={outgoing ? undefined : () => onPhotoClick?.(photoSrc)}
              />
            ) : (
              <div className="top-performer-avatar top-performer-avatar--emoji" role="img" aria-label="Default employee profile">
                👤
              </div>
            )}
            <span className="star-badge" aria-hidden="true">{activeSlide.emoji || '⭐'}</span>
          </div>
          <h4 className="top-performer-name">{activeSlide.name}</h4>
          {(activeSlide.userCode || activeSlide.userId) && (
            <p className="top-performer-employee-id">{activeSlide.userCode || activeSlide.userId}</p>
          )}
        </div>

        <div className="top-performer-info">
          <p className="top-performer-purpose">
            {activeSlide.purpose || 'Outstanding contribution and consistent performance.'}
          </p>
        </div>

        {gifSrc && (
          <div className="top-performer-award-panel">
            <img
              src={gifSrc}
              alt="Celebration"
              className="top-performer-gif"
            />
          </div>
        )}


      </div>
    </div></div>
  );
};

export default TopPerformerCarousel;

import { lireOptionsJournal } from './journalisation.js';

describe('lireOptionsJournal', () => {
  it('par défaut : JSON ECS au niveau info, comme en production', () => {
    expect(lireOptionsJournal({})).toEqual({ format: 'ecs', niveau: 'info' });
  });

  it('lit LOG_FORMAT et LOG_LEVEL', () => {
    expect(
      lireOptionsJournal({ LOG_FORMAT: 'texte', LOG_LEVEL: 'debug' }),
    ).toEqual({
      format: 'texte',
      niveau: 'debug',
    });
  });

  it('refuse un format inconnu', () => {
    expect(() => lireOptionsJournal({ LOG_FORMAT: 'xml' })).toThrow(
      /LOG_FORMAT invalide/,
    );
  });
});

/** File de test : reçoit les réponses de payment-service, pour que les tests les lisent. */
export const FILE_REPONSES = 'test.reponses-du-paiement';
/** La file morte de payment-service (infra/rabbitmq/definitions.json). */
export const FILE_MORTE = 'payment-service.evenements.dlq';
/** Délai de la file d'attente pendant les tests (politique RabbitMQ) ; 10 s en vrai. */
export const DELAI_ATTENTE_TESTS_MS = 500;

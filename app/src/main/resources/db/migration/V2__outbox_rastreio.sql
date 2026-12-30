-- atributos da mensagem no sqs: saga e trace de quem gerou
ALTER TABLE outbox ADD COLUMN saga_id VARCHAR(100);
ALTER TABLE outbox ADD COLUMN trace VARCHAR(1000);

# g52-billing-service-tech-challenge

Billing Service do Tech Challenge (Grupo 52), um dos três microsserviços da Fase 4. Gera o orçamento, recebe a aprovação do cliente, cobra pelo Mercado Pago, estorna e emite a nota fiscal.

A arquitetura completa, a saga e o contrato das mensagens estão em [`g52-app-tech-challenge/docs/arquitetura`](https://github.com/Teplotax/g52-app-tech-challenge/tree/main/docs/arquitetura).

## Visão geral

| Item | Detalhe |
|---|---|
| Aplicação | Java 21 e Spring Boot 4, em `app/` |
| Banco | RDS PostgreSQL próprio (`g52-rds-billing-<ambiente>`), criado pelo Terraform deste repositório, com as credenciais no secret `g52-rds-billing-<ambiente>/credentials`. |
| Fila de entrada | `g52-billing-commands-<ambiente>`, com DLQ e `maxReceiveCount` 5, criada pelo `g52-infra-sqs-tech-challenge` |
| Envia para | `g52-os-saga-replies` |
| Kubernetes | Namespace `billing` no cluster `eks-tech-challenge-<ambiente>`, exposto pelo ALB compartilhado (`group.order` 10) |
| Rotas no ALB | `/ordensDeServico/*/aprovar`, `/ordensDeServico/*/recusar`, `/orcamentos`, `/pagamentos`, `/aprovacao` e `/webhooks/mercadopago`, além de `/billing/info` |

## Rotas

| Rota | Quem usa |
|---|---|
| `GET /orcamentos/{osId}` | Equipe e cliente (token por CPF, só o próprio) |
| `POST /ordensDeServico/{osId}/aprovar` | Equipe e cliente. Corpo opcional `{"servicosAprovados": [ids]}`; sem corpo aprova todos |
| `POST /ordensDeServico/{osId}/recusar` | Equipe e cliente. Corpo opcional `{"motivo": "..."}` |
| `GET /pagamentos/{osId}` | Equipe e cliente, com o link de pagamento e os estornos |
| `GET, POST /aprovacao/{osId}?token=...` | Página do link do e-mail do orçamento, sem login, validada pelo token HMAC |
| `POST /webhooks/mercadopago` | Mercado Pago, sem login, validado pela assinatura `x-signature` |

Os IDs de `servicosAprovados` são os do catálogo do Execution Service, os mesmos que seguem no `ReservarItens`. Aprovar ou recusar um orçamento que não está mais aguardando responde 409.

## Saga e dados

- Comandos recebidos: `GerarOrcamento`, `CancelarOrcamento`, `CriarCobranca`, `CancelarCobranca`, `EstornarPagamento` e `EmitirNotaFiscal`. As respostas vão para a outbox e dali para `g52-os-saga-replies`.
- O ID de cada mensagem recebida é gravado em `mensagem_processada` na mesma transação do efeito. Mensagem repetida é descartada.
- O orçamento guarda a cópia do cliente e do veículo e os itens do diagnóstico com o preço de catálogo. O cliente recebe o e-mail com o PDF e o link de aprovação; sem SMTP (`SPRING_MAIL_HOST`), o link vai para o log.
- A cobrança vem com o serviço pronto. Ela cria uma preferência do Checkout Pro com `external_reference` igual ao ID da OS e `X-Idempotency-Key` igual ao ID da mensagem. Erro técnico no Mercado Pago devolve a mensagem para a fila; no quinto recebimento, antes da DLQ, a resposta é `CobrancaFalhou`.
- Pagamento recusado continua em aberto, no mesmo link. Um `CriarCobranca` repetido devolve o link atual ou, se ele venceu, confere no Mercado Pago se já foi pago e cria outro no mesmo pagamento. Um segundo pagamento aprovado da mesma OS é estornado.
- O webhook não confia no corpo: confere a assinatura e consulta `GET /v1/payments/{id}`. Um job consulta as cobranças em aberto a cada 5 minutos, para o caso de notificação perdida, e ignora pagamento anterior à cobrança (banco recriado repete os IDs das OS).
- `CancelarCobranca` e `EstornarPagamento` continuam aceitos, mas a saga não os envia mais. `CancelarCobranca` confere no Mercado Pago se já existe pagamento aprovado antes de expirar a preferência. Se existir, estorna e responde `PagamentoEstornado`. Pagamento aprovado depois do cancelamento também é estornado.
- As compensações sempre respondem, mesmo sem nada para desfazer. A nota fiscal é fictícia e vai por e-mail em PDF.
- Outbox enviada e mensagens processadas com mais de 7 dias são apagadas uma vez por dia.

## Estrutura

| Pasta | Conteúdo |
|---|---|
| `app/` | Código, testes e Dockerfile (com o agente do New Relic) |
| `infra/` | Terraform do serviço: ECR, role IRSA (com permissão nas filas pelo nome) e o RDS PostgreSQL do serviço. Um `terraform.tfvars` por ambiente em `infra/inventories` |
| `k8s/` | Namespace, service account, ConfigMap, Secret, Deployment, Service, Ingress e HPA |
| `.pipes.yml` | Configuração das pipelines e flag `destroy` de cada ambiente |

## Pipelines

Fluxo de branches igual ao dos outros repositórios do grupo: `feature/**`, `develop`, `release/*` e `main`.

| Workflow | Gatilho | O que faz |
|---|---|---|
| `1 - [FEAT] Build & PR` | Push em `feature/**` | Testes, cobertura, SonarCloud e PR para `develop` |
| `2 - [DEV] Build and Deploy` | Push em `develop` | Deploy em dev e PR para `release/vX.X.X` |
| `3 - [HOM] CI` | Push em `release/*` | Testes e cobertura, check do PR para `main` |
| `3 - [HOM] Deploy & Promote` | Merge do PR de `develop` em `release/*` | Deploy em hom e PR para `main` |
| `5 - [PROD] Deploy` | Push em `main` | Deploy em prod |

O deploy (`deploy.yml`) roda nesta ordem:

1. Testes com JaCoCo. O build falha com menos de 80% de cobertura de linhas ou de branches.
2. Análise no SonarCloud, com espera pelo quality gate (só na `main`, limite do plano gratuito).
3. Terraform do serviço.
4. Imagem no ECR, com a tag do commit.
5. Manifestos no EKS, com rollout e um teste em `/billing/info` pelo ALB.

Com `destroy: true` no `.pipes.yml`, o mesmo fluxo remove os manifestos e depois a infraestrutura do serviço. O serviço precisa ser destruído antes do EKS, porque o Terraform consulta o cluster.

## Testes e cobertura

[![Quality gate](https://sonarcloud.io/api/project_badges/measure?project=Teplotax_g52-billing-service-tech-challenge&metric=alert_status)](https://sonarcloud.io/summary/overall?id=Teplotax_g52-billing-service-tech-challenge)
[![Cobertura](https://sonarcloud.io/api/project_badges/measure?project=Teplotax_g52-billing-service-tech-challenge&metric=coverage)](https://sonarcloud.io/summary/overall?id=Teplotax_g52-billing-service-tech-challenge)

| Testes | Linhas | Branches | Mínimo |
|---|---|---|---|
| 90 | 98,4% | 88,5% | 80% |

Medido com o JaCoCo em 29/12/2026. O número atual sai no resumo de cada execução do [CI](https://github.com/Teplotax/g52-billing-service-tech-challenge/actions), com o relatório completo no artefato `jacoco`. Os badges são da última análise da `main`.

## Configuração no GitHub

| Nome | Tipo | Onde | Uso |
|---|---|---|---|
| `AWS_ACCOUNT_ID` | Variável | Repositório | Role de deploy e bucket do state do Terraform |
| `SONAR_TOKEN` | Secret | Repositório | Análise no SonarCloud; sem ele a etapa é pulada com aviso |
| `NEW_RELIC_LICENSE_KEY` | Secret | Ambiente | Liga o agente do New Relic; sem ele o agente fica desligado |
| `MP_ACCESS_TOKEN` | Secret | Ambiente | Access token do Mercado Pago (credencial de teste em dev e hom) |
| `MP_WEBHOOK_SECRET` | Secret | Ambiente | Assinatura secreta do webhook, configurada no painel do Mercado Pago |

## Rodando localmente

```bash
cd app
./mvnw verify
```

Os testes usam H2 no modo PostgreSQL com as migrations reais, e o Mercado Pago é simulado com WireMock. O relatório de cobertura fica em `app/target/site/jacoco/index.html`.

Para subir a aplicação é preciso um PostgreSQL (`DB_HOST`, `DB_NAME`, `DB_USERNAME` e `DB_PASSWORD`, padrão `billing` em `localhost:5432`). Sem a Lambda e sem o SQS:

```bash
AUTH_ENABLED=false SQS_CONSUMIR=false OUTBOX_PUBLICAR=false ./mvnw spring-boot:run
```

Para falar com o Mercado Pago, informe `MP_ACCESS_TOKEN` (credencial de teste). Sem `API_BASE_URL` em HTTPS a preferência sai sem `notification_url`, e a confirmação chega pela consulta periódica. A aplicação sobe na porta 8080, e `GET /billing/info` devolve o nome do serviço e o ambiente.

## Repositórios do projeto

| Repositório | Conteúdo |
|---|---|
| [g52-os-service-tech-challenge](https://github.com/Teplotax/g52-os-service-tech-challenge) | OS Service e orquestrador da saga |
| [g52-billing-service-tech-challenge](https://github.com/Teplotax/g52-billing-service-tech-challenge) | Billing Service |
| [g52-execution-service-tech-challenge](https://github.com/Teplotax/g52-execution-service-tech-challenge) | Execution Service |
| [g52-infra-eks-tech-challenge](https://github.com/Teplotax/g52-infra-eks-tech-challenge) | Cluster EKS e observabilidade |
| [g52-infra-rds-tech-challenge](https://github.com/Teplotax/g52-infra-rds-tech-challenge) | Banco do OS Service |
| [g52-infra-sqs-tech-challenge](https://github.com/Teplotax/g52-infra-sqs-tech-challenge) | Filas SQS e DLQs de todos os serviços |
| [g52-infra-gateway-tech-challenge](https://github.com/Teplotax/g52-infra-gateway-tech-challenge) | REST API do API Gateway |
| [g52-api-tech-challenge-v1-ext](https://github.com/Teplotax/g52-api-tech-challenge-v1-ext) | Contrato OpenAPI |
| [g52-lambda-tech-challenge](https://github.com/Teplotax/g52-lambda-tech-challenge) | Autenticação |
| [g52-app-tech-challenge](https://github.com/Teplotax/g52-app-tech-challenge) | Monolito da Fase 3 e documentação de arquitetura |

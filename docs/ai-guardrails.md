# Guardrails de IA

O Money Flow chama a OpenAI por quatro portas: o agente (texto e voz), a captura rápida, a leitura de comprovante de Bitcoin e a importação de extrato em PDF ou print. Este documento descreve as proteções em volta dessas chamadas. O mapa completo de riscos fica fora do repositório, no documento de auditoria.

## Um ponto único para toda chamada

O bean `OpenAIClient` do app é o `GuardedOpenAIClient`, um proxy em volta do cliente oficial. Toda chamada a `responses().create(...)` e `audio().transcriptions().create(...)` passa por ele, inclusive as de funcionalidades novas, sem que elas precisem saber disso:

| Proteção | O que faz |
| --- | --- |
| Teto diário global | Soma o custo estimado do dia (UTC) em `ai_usage`. Ao chegar em `AI_DAILY_BUDGET_USD`, nada mais é enviado e as rotas de IA respondem `503 AI_PAUSED` até a meia-noite UTC. |
| Interruptor | `AI_ENABLED=false` pausa a IA na hora; o resto do app segue funcionando. |
| `store(false)` | A OpenAI não guarda as respostas, que levam dados financeiros. |
| `safety_identifier` | Hash do id do dono: a OpenAI consegue apontar uma conta abusiva sem receber nome ou e-mail. |
| Timeout por recurso | 30 s para agente, captura e transcrição; 60 s para comprovante; 180 s para extrato. No máximo 1 nova tentativa. |
| Registro de uso | Uma linha em `ai_usage` por chamada: dono, recurso, modelo, tokens, custo estimado, duração e sucesso. Nunca o texto, valores ou respostas. |

Dono e recurso vêm da requisição atual (principal do token e caminho da URL). O custo é estimado pela tabela de preços em `AiUsageService`; modelo desconhecido é cobrado como o mais caro, para o teto errar para o lado seguro.

## Antes de chegar ao controller

`AbuseGuardFilter` roda antes da autenticação:

- 5 cadastros por IP por hora (`AI_REGISTER_PER_HOUR`), para ninguém criar contas em massa e multiplicar as cotas;
- 30 requisições de IA por IP por minuto (`AI_REQUESTS_PER_MINUTE`);
- com a IA pausada, as rotas de IA respondem 503 antes de gastar cota.

O IP é a última entrada de `X-Forwarded-For`, a que o Traefik viu; entradas anteriores podem ser forjadas pelo cliente.

## Cotas por conta

Além das cotas diárias (20 voz, 100 texto), uma conta com menos de 24 horas tem 5 voz e 20 texto. Conta descartável deixa de valer a pena.

## O agente só grava o que você disse

O agente reescreve a frase antes de chamar `register_transaction`, e um segundo modelo extrai o valor. Antes de salvar, o valor tem que estar entre os números que o dono disse nesta mensagem ou na anterior (`SpokenAmounts`: "40,50", "1.500", "2 mil", "quarenta e cinco", "two hundred"). Se não estiver, nada é gravado e o agente pede para repetir (`AMOUNT_NOT_SAID`). Isso também fecha o caminho de um texto plantado numa descrição de transação ditar um valor.

Acima de R$ 50 mil, € 10 mil ou US$ 10 mil, o agente pergunta antes (`NEEDS_CONFIRMATION`) e só grava depois do "sim" numa nova mensagem.

Continuam valendo as proteções do agente: dono sempre vem do token, nenhuma ferramenta aceita id de dono, conta ou transação, e escrita é bloqueada no turno depois de ler descrições de transação.

## Consultar o gasto

`GET /api/admin/ai-usage` (só admin) devolve o gasto estimado de hoje, o teto, se está pausado, o gasto por recurso e os 10 donos que mais gastaram.

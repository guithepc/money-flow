# ADR 0001: Criptografia dos dados financeiros

- **Status:** Proposto (a IA rascunhou, o Guilherme decide)
- **Data:** 2026-11-30
- **Issues:** PCT-51 (épico), PCT-53 (este ADR). Próximos passos: PCT-54 a PCT-58.
- **Substitui:** nada. Continua o Nível 0 (PRs #35 e #37, `docs/backups.md`).

> **Nota (2026-12-06):** o bot do Telegram foi removido no #62. As menções ao bot abaixo descrevem o contexto da época; sem ele, a objeção ao Nível 3 muda, mas o agente e a importação de extrato ainda precisam do texto em claro no servidor. Ver [docs/improvements.md](../improvements.md#9-field-level-encryption-adr-0001).

## Resumo em uma frase

Vamos cifrar na aplicação, com uma chave por usuário, os textos que identificam a vida financeira de alguém (descrições, nomes de contas e categorias, nome do usuário, rascunho do onboarding), para que quem só tem acesso ao banco ou a um backup não consiga lê-los. A chave mestra (KEK) fica fora do banco, em variável de ambiente na VPS, e pode ser trocada depois por um Vault ou KMS sem mudar os dados.

## Contexto

O Money Flow guarda no Postgres, em texto claro, tudo o que o usuário registra: o que comprou, quanto gastou, em qual banco tem conta e quanto tem nela. Hoje qualquer pessoa que consiga rodar um `SELECT` lê isso.

### O que é sensível

| Tabela | Colunas sensíveis | Como o código usa hoje |
|---|---|---|
| `transactions` | `description`, `amount` | `SUM`, `GROUP BY` e `date_trunc` em SQL (`TransactionsRepository`, cerca de 20 queries) |
| `account` | `description` (nome do banco), `balance` | unicidade por dono sem diferenciar maiúsculas (`existsByOwnerOwnerIdAndDescriptionIgnoreCase`); saldo atualizado em SQL com `balance = balance ± :amount` |
| `category` | `description` | `UNIQUE (owner_id, description)`, `ON CONFLICT DO NOTHING`, `GROUP BY t.category.description` |
| `recurring_payment` | `description`, `amount` | só leitura e escrita simples |
| `owner` | `name`, `email`, `onboarding_draft` (JSON com nome e saldo da conta em criação) | `email` é chave de login e de reset de senha (`findByEmail`, `findAllByEmailIgnoreCase`) |
| fora do banco | backups, logs, áudio e transcrição enviados à OpenAI, mensagens no Telegram | Nível 0 já cifra backups e tirou valores dos logs |

O que **não** é sensível no mesmo grau e fica em claro: ids, `owner_id`, datas, `operation_type`, moeda, contadores (`voice_usage`), hashes de senha e tokens (já são hashes), `telegram_chat_id`. As métricas do Admin (`MetricsRepository`) só contam linhas e continuam funcionando.

## Modelo de ameaça

Atacantes, do mais provável ao menos provável, e o que cada um tem nas mãos:

| # | Quem | O que tem | Exemplo |
|---|---|---|---|
| A1 | Disco roubado ou backup vazado | arquivos do volume `pgdata` ou um `.sql.age` | snapshot da VPS exposto pelo provedor, backup copiado para lugar errado |
| A2 | Quem tem acesso ao banco | conexão SQL, ou um dump | credencial `DB_USER`/`DB_PASS` vazada, SQL injection que só lê, ferramenta de BI ligada ao banco |
| A3 | Quem tem acesso ao servidor da aplicação | shell na VPS ou no container `backend`, `docker inspect`, memória do processo | conta root comprometida, dependência maliciosa rodando dentro do backend |
| A4 | O próprio operador | tudo que o A3 tem, mais o código e o deploy | o Guilherme, ou quem ele contratar para operar |

**Alvo principal deste ADR: A2.** A1 já está coberto pelo Nível 0. A3 e A4 só são estreitados no Nível 2 e só são resolvidos de verdade no Nível 3, que conflita com o bot (ver abaixo).

**Fora do escopo:** Telegram (não é ponta a ponta para bots), OpenAI (recebe o áudio e a transcrição de cada mensagem de voz), o navegador do usuário e o próprio usuário. Isso vai para a política de privacidade, não para a criptografia.

## Opções consideradas

| Nível | O que é | Protege contra | Custo |
|---|---|---|---|
| **0** (feito) | Backups cifrados com `age`, sem valores nos logs | A1 (backups) | já pago |
| **1** | Criptografia de campo na aplicação (Google Tink, AES-256-GCM) via `AttributeConverter` do JPA. Envelope: uma DEK por usuário, cifrada por uma KEK fora do banco | A1, A2 | médio: blind index para unicidade, agregações saem do SQL se `amount` for cifrado |
| **2** | Nível 1 com a KEK no Vault Transit ou num KMS, que audita cada decrypt | A1, A2, estreita A3 (o atacante precisa usar a aplicação viva e deixa rastro) | operar um Vault na VPS ou pagar um KMS; latência por DEK aberta |
| **3** | Chave do usuário derivada da senha (Argon2id), zero-knowledge | A1 a A4 | o bot recebe mensagens com o usuário deslogado e não teria a chave; reset de senha apaga os dados |
| ✗ | `pgcrypto` com a chave na query | pouco | a chave aparece em `pg_stat_statements` e nos logs do Postgres, ou seja, para o A2 |
| ✗ | TDE / cifrar só o volume | A1 | o Postgres entrega os dados em claro para quem se conecta, então não ajuda contra o A2 |

## Decisão

**Adotar o Nível 1 agora**, com a KEK em variável de ambiente na VPS e uma interface que permita trocar para o Nível 2 sem recifrar dados.

### O que é cifrado no Nível 1

| Coluna | Decisão | Observação |
|---|---|---|
| `transactions.description` | cifrar | é o dado mais revelador ("farmácia", "aluguel", nome de pessoa) |
| `account.description` | cifrar + blind index | unicidade por dono, sem diferenciar maiúsculas |
| `category.description` | cifrar + blind index | `UNIQUE (owner_id, description)` passa a ser `UNIQUE (owner_id, description_bidx)` |
| `recurring_payment.description` | cifrar | |
| `owner.name` | cifrar | |
| `owner.onboarding_draft` | cifrar o JSON inteiro | contém nome e saldo antes de virarem conta |
| `transactions.amount`, `recurring_payment.amount`, `account.balance` | **em claro por enquanto, decisão final na PCT-55** | ver "Valores" abaixo |
| `owner.email` | **em claro** | é o identificador de login e de reset de senha, consultado antes de existir qualquer chave aberta. Um blind index global resolveria a busca, mas o e-mail também é necessário para enviar o reset. Revisitar no Nível 2 |

### Valores (`amount` e `balance`)

Valor sem descrição, sem categoria legível e sem nome de conta diz pouco: o A2 vê "alguém gastou 25,90 em 12/11 na conta 7, categoria 31". Cifrar os valores tira do SQL:

- as ~20 agregações do `TransactionsRepository` (somas por período, por categoria, por mês e por dia), que teriam de rodar na aplicação;
- o `UPDATE account SET balance = balance ± :amount`, que viraria ler, decifrar, somar e regravar sob `SELECT ... FOR UPDATE`.

Por isso a decisão sobre valores fica para a **PCT-55**, com os números do benchmark da **PCT-54** (agregar 1 ano de transações na aplicação vs. no SQL). Este ADR será atualizado com a escolha. A tabela "Quem lê o saldo" abaixo mostra os dois resultados possíveis.

## Hierarquia de chaves

```mermaid
flowchart TD
    KEK["KEK (Tink AEAD keyset, AES-256-GCM)<br/>env var MONEY_FLOW_KEK na VPS<br/>nunca vai para o banco nem para o backup"]
    subgraph banco["Postgres: tabela owner_key (uma linha por usuário)"]
        DEK["DEK do usuário (AES-256-GCM)<br/>guardada cifrada pela KEK"]
        BIK["Chave de blind index do usuário (HMAC-SHA256)<br/>guardada cifrada pela KEK"]
    end
    KEK -- "cifra / decifra" --> DEK
    KEK -- "cifra / decifra" --> BIK
    DEK --> F1["transactions.description"]
    DEK --> F2["account.description"]
    DEK --> F3["category.description"]
    DEK --> F4["recurring_payment.description"]
    DEK --> F5["owner.name, owner.onboarding_draft"]
    BIK --> B1["account.description_bidx"]
    BIK --> B2["category.description_bidx"]
```

Em texto, para quem lê sem renderizar:

```
KEK (env var, fora do banco)
 └── por usuário, na tabela owner_key, cifradas pela KEK:
      ├── DEK (AEAD)        → descrições, nome, onboarding_draft
      └── chave HMAC (bidx) → description_bidx de account e category
```

### Detalhes

- **Biblioteca:** Google Tink, primitiva `Aead` com `AES256_GCM`. A KEK é um keyset Tink (permite várias chaves, uma primária), e cada DEK é cifrada com `KEK.encrypt(dek, aad = "owner_key:" + owner_id)`.
- **Formato no banco:** colunas `bytea` com a saída do Tink (prefixo com o id da chave + nonce + texto cifrado + tag). O prefixo permite trocar a DEK de um usuário sem ambiguidade.
- **Dados associados (AAD):** cada campo é cifrado com `aad = tabela.coluna + ":" + owner_id`. Isso impede copiar o texto cifrado de um usuário para a linha de outro, ou de uma coluna para outra, e conseguir que a aplicação o decifre.
- **Blind index:** `HMAC-SHA256(chave_bidx_do_usuário, normalizar(texto))`, onde `normalizar` faz `trim` + `lower` + Unicode NFC, igual à regra de unicidade atual. Chave por usuário, então o mesmo nome em dois usuários dá índices diferentes e o A2 não consegue cruzar usuários. Custo: o A2 ainda vê quando o mesmo usuário repete um nome, o que já é óbvio pelos ids.
- **Onde abre:** a aplicação abre a DEK no começo de cada request (dashboard, após o JWT) ou de cada update do bot (após achar o `owner` pelo `telegram_chat_id`). Cache em memória com TTL curto (ex.: 5 min) para não chamar a KEK a cada campo. O bot continua funcionando deslogado porque a KEK está com a aplicação.
- **Integração com JPA:** `AttributeConverter<String, byte[]>` que lê o `owner_id` de um contexto da requisição. Se o converter não tiver acesso limpo ao `owner_id`, a PCT-54 decide entre isso e cifrar no serviço antes de salvar.
- **Migração (PCT-54):** colunas novas `*_enc` e `*_bidx` ao lado das atuais → escrever nas duas → backfill → ler das novas → remover as em claro → conferir com `SELECT` direto no banco → deixar os backups antigos (que têm o texto claro) expirarem. Backups com rótulo (`pre-deploy`, `manual`) não expiram sozinhos e precisam ser apagados à mão.

## Onde a KEK mora e como trocar

### Agora (Nível 1)

- Keyset Tink em JSON, codificado em base64, na variável `MONEY_FLOW_KEK` do `.env` da VPS, passado ao container `backend` pelo `docker-compose.yml`, como já é feito com `JWT_SECRET`.
- Gerado na máquina do Guilherme com `tinkey create-keyset --key-template AES256_GCM`. Uma cópia vai para o gerenciador de senhas, junto com a chave privada do `age`. **Sem ela, todos os dados cifrados ficam ilegíveis para sempre, inclusive nos backups.**
- A aplicação não sobe se `MONEY_FLOW_KEK` faltar ou for inválida.
- Limitação aceita: quem tem root na VPS lê a variável com `docker inspect` ou `/proc/<pid>/environ`. Isso é o A3, que o Nível 1 não promete cobrir.

### Rotação da KEK (troca de rotina ou após suspeita de vazamento)

Como a KEK só cifra as DEKs (uma linha por usuário), rotacionar é barato e não toca nos dados:

1. Adicionar uma chave nova ao keyset e torná-la primária; publicar o keyset com as duas chaves.
2. Job que relê cada linha de `owner_key`, decifra a DEK com a chave antiga e recifra com a nova.
3. Quando nenhuma linha usar mais a chave antiga, removê-la do keyset e publicar de novo.

Atenção: backups feitos antes do passo 3 só abrem com o keyset antigo. Guardar o keyset antigo enquanto esses backups existirem (14 dias para os diários).

### Rotação de uma DEK

Só em caso de suspeita sobre um usuário: gerar DEK nova, recifrar os campos desse usuário, apagar a antiga. Não é rotina.

### Depois (Nível 2, PCT-57)

Trocar a implementação de `KekProvider` de "keyset em env var" para "Vault Transit" ou "KMS". As DEKs são recifradas uma vez com a KEK remota (mesmo job da rotação) e o dado em si não muda. A partir daí a KEK nunca está na memória da VPS e cada decrypt fica registrado.

## Exclusão de conta (crypto-shredding, PCT-56)

Apagar o usuário passa a apagar a linha dele em `owner_key`. Sem a DEK, o que sobrar do usuário em qualquer lugar fica ilegível.

Limitação honesta: os backups anteriores à exclusão ainda têm a DEK cifrada pela KEK. Então o dado do usuário apagado continua legível para quem tiver **o backup, a chave privada do `age` e a KEK** até esses backups saírem (14 dias para os diários; os com rótulo, quando forem apagados à mão). A PCT-56 decide se isso basta ou se as DEKs devem ficar num lugar que não entra no backup.

## O que fica desprotegido depois do Nível 1

- **Valores e saldos**, até a PCT-55 decidir.
- **E-mail** do usuário.
- **Metadados:** quantas transações cada usuário tem, em quais datas, de que tipo (gasto ou entrada), em qual moeda, e quais transações compartilham conta e categoria.
- **Tamanho aproximado** dos textos (o AES-GCM não esconde o comprimento).
- **Tudo, para A3 e A4:** quem controla a aplicação viva tem a KEK e abre qualquer DEK.
- **Terceiros:** Telegram vê as mensagens; OpenAI vê áudio e transcrição das mensagens de voz.

## Quem consegue ler o saldo de um cliente

| Quem | Hoje | Depois do Nível 1, valores em claro | Depois do Nível 1, valores cifrados |
|---|---|---|---|
| Disco ou backup vazado (A1) | Não, para backups (`age`). Sim, para o volume do Postgres se o disco for lido direto | Vê números soltos, sem saber de que banco ou de quê | Não |
| Quem tem acesso ao banco (A2) | **Sim**, com nome da conta e descrição de cada gasto | Vê o número do saldo e os valores ligados a ids, sem nome de conta, categoria ou descrição | **Não** |
| Quem tem shell na VPS (A3) | Sim | Sim (lê a KEK da env var) | Sim (lê a KEK da env var) |
| O operador (A4) | Sim | Sim | Sim |
| A aplicação, para mostrar ao usuário | Sim | Sim | Sim |

## Consequências

**Boas**
- Quem só tem o banco (A2) deixa de ler o que o usuário comprou e onde guarda dinheiro.
- A exclusão de conta passa a ter efeito real também sobre dados que sobraram em réplicas e backups, depois que estes expiram.
- A troca para Vault ou KMS fica isolada numa interface.
- Material para o write-up (PCT-58).

**Ruins**
- Uma chave a mais para não perder. Perder a KEK é perder todos os dados.
- `ORDER BY` e busca por descrição saem do SQL (hoje não há busca por descrição; `GROUP BY t.category.description` vira `GROUP BY category_id`).
- Debug direto no banco fica mais difícil: o `SELECT` mostra bytes.
- Cada request paga decifrar alguns campos (microssegundos por campo com AES-GCM) e abrir a DEK (cacheada).
- Se os valores forem cifrados (PCT-55), relatórios passam a somar na aplicação.

## Próximos passos

1. **PCT-54:** PoC com Tink + `AttributeConverter` em `transactions.description` e `account.description`, blind index de `account`, migração em etapas e benchmark de agregação.
2. **PCT-55:** decidir valores com o benchmark e atualizar a seção "Valores" e a tabela "Quem lê o saldo".
3. **PCT-56:** crypto-shredding na exclusão de conta, com teste de restauração de backup.
4. **PCT-57:** avaliar Vault Transit vs. KMS e as opções para o bot num Nível 3.
5. **PCT-58:** write-up e post.
6. Atualizar a política de privacidade sobre Telegram e OpenAI.

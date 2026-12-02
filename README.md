# poreid
Componente java para interagir com o Cartão de Cidadão emitido pela República Portuguesa.

Sendo um componente desenvolvido em Java recorrendo à API Java Smart Card I/O, permite a manipulação das operações disponíveis no smart card que constitui o documento de identificação eletrónica do cidadão português. 

Facilita a execução de instruções de leitura de ficheiros ou parte específicas destes para a obtenção de dados públicos de identificação do Cartão de Cidadão, assim como os dados de morada protegidos por PIN. 

Constitui-se um JCA Security Provider facilitando a execução de operações criptográficas de assinatura digital usando o certificado de assinatura digital qualificada ou de autenticação disponíveis no smart card.

Temos consciência de que existe muito pouca informação no que diz respeito a operações criptográficas e sobre ficheiros do Cartão de Cidadão. Embora não sejamos autoridade na matéria, estamos disponíveis a partilhar o nosso conhecimento arduamente adquirido com quem se depare com as dificuldades com que já nos debatemos e tenha necessidade de criar software que use este mecanismo extraordinário que é o Cartão de Cidadão. Por isso, se for o caso, não hesite em nos contactar. 

Num projeto com maven basta adicionar
```
<dependency>
  <groupId>org.poreid</groupId>
  <artifactId>poreid</artifactId>
  <version>2.0.0-SNAPSHOT</version>
</dependency>
```
(a versão 2.0.0 ainda não está publicada no Maven Central: compile com `mvn install` dentro da pasta `poreid`; o jar fica em `poreid/target/`)

## Versão 2.0.0 - Cartão de Cidadão 2.0 e Java moderno

Funcionalidades portadas do middleware oficial [autenticacao.gov](https://github.com/amagovpt/autenticacao.gov):

* **Cartão de Cidadão 2.0** (applet IAS v5, emitido desde 2024) - classe `org.poreid.cc.ias5.IAS5Card`:
  * dados de identificação (DG13 em ASN.1), MRZ (DG1), fotografia (DG2, jpeg2000), SOD e chave pública EC do cartão;
  * certificados de autenticação e de assinatura qualificada e respetivas cadeias;
  * assinatura ECDSA (SHA-1/256/384/512) e operações de PIN (verificação, estado, alteração);
  * `CitizenCard.isCC2()` e `CitizenCardIdAttributes.isCC2()` indicam o tipo de cartão;
  * apenas interface com contacto (a interface sem contacto exige PACE/CAN).
* Deteção de cartões cujo ATR não consta da configuração, pelas aplicações presentes no cartão.
* Fornecedor JCA: `SHA1/SHA256/SHA384/SHA512/NONEwithECDSA` (assinatura convertida para DER); `POReIDPrivateKey.getAlgorithm()` devolve `EC` no CC 2.0.
* Keystore com as ECs: Cartão de Cidadão 006, 007 e 008, ECRaizEstado 002 e sub-ECs do CC 2.0 (0019, 0020).
* Cadeias de certificação construídas mesmo que uma EC intermédia tenha expirado (ex: "Cartão de Cidadão 003", expirada em 2026).

Compatibilidade com Java 11+ (Java 8 a 21 testados na compilação):

* A configuração deixou de usar JAXB (`javax.xml.bind`, removido do Java 11), que impedia o carregamento da biblioteca.
* O `POReIDProvider` deixou de falhar em Java 18+ (o `SecurityManager` só é instalado até ao Java 16).
* `pom.xml`: Java 8 como alvo, testes ativos, `javadoc`/`gpg` apenas no perfil `release`.

Limitações do CC 2.0 (iguais às do middleware oficial):

* A **morada não está no cartão**: `getAddress()` lança `POReIDException`. O middleware oficial obtém-na online, com autenticação mútua entre o cartão e o serviço do Estado; essa leitura remota não está implementada. O middleware oficial passou também a obter online a morada dos cartões 1.0; nesses cartões o POReID mantém a leitura do ficheiro de morada do chip, que pode não refletir alterações recentes.
* Não existem notas pessoais (`readPersonalNotes()`/`savePersonalNotes()` lançam `SmartCardFileException`).
* `sign()` chamado diretamente no cartão devolve a assinatura ECDSA no formato r||s; use `ECDSASignatureEncoding.toDER()` ou o fornecedor JCA para obter DER.

[![](https://scan.coverity.com/projects/3946/badge.svg)](https://scan.coverity.com/projects/3946)

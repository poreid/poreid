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

Funcionalidades portadas do middleware oficial [autenticacao.gov](https://github.com/amagovpt/autenticacao.gov), distribuídas, como todo o POReID, sob a licença MIT ([LICENSE.txt](poreid/LICENSE.txt)):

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
* **Leitura remota da morada** (CC 1.0 e CC 2.0), com o mesmo protocolo do middleware oficial - ver abaixo.

### Morada

Desde 2023 as alterações de morada deixaram de ser gravadas no chip; no CC 2.0 a morada nem sequer existe no chip.
Tal como o middleware oficial, `getAddress()` / `getAddress(pin)` obtém agora a morada através do serviço do Estado,
com autenticação mútua entre o cartão e o servidor:

* CC 1.0 (IAS v4): `https://morada.cartaodecidadao.pt/readaddress/...` (Diffie-Hellman + certificado CV + challenge/response)
* CC 2.0 (IAS v5): `https://morada2.cartaodecidadao.pt/readaddressCC2/...` (ECDH + autenticação mútua em secure messaging)

Requer o PIN de morada e acesso à Internet (o proxy indicado em `CardFactory.getCard(proxy)` é utilizado).
Os erros são devolvidos como `RemoteAddressException`, com `getReason()` (ligação, certificado TLS, documento expirado,
certificado revogado, alteração de morada pendente, ...). `CitizenCardAddressAttributes.isRemote()` indica a origem dos dados.

* `getAddressFromChip(pin)` lê a morada gravada no chip (apenas CC 1.0; pode estar desatualizada).
* `RemoteAddress.setBaseURLs(...)` ou as propriedades `poreid.remoteaddress.url` / `poreid.remoteaddress.cc2.url` alteram os
  endereços (ex: `RemoteAddress.TEST_URL` para o ambiente de testes); `RemoteAddress.setTransport(...)` permite um cliente HTTP próprio.
* Os cartões IAS 1.01 (anteriores a 2014) não suportam o protocolo: é lida a morada do chip.

Compatibilidade com Java 11+ (Java 8 a 21 testados na compilação):

* A configuração deixou de usar JAXB (`javax.xml.bind`, removido do Java 11), que impedia o carregamento da biblioteca.
* O `POReIDProvider` deixou de falhar em Java 18+ (o `SecurityManager` só é instalado até ao Java 16).
* `pom.xml`: Java 8 como alvo, testes ativos, `javadoc`/`gpg` apenas no perfil `release`.

Limitações do CC 2.0 (iguais às do middleware oficial):

* Não existem notas pessoais (`readPersonalNotes()`/`savePersonalNotes()` lançam `SmartCardFileException`).
* `sign()` chamado diretamente no cartão devolve a assinatura ECDSA no formato r||s; use `ECDSASignatureEncoding.toDER()` ou o fornecedor JCA para obter DER.

[![](https://scan.coverity.com/projects/3946/badge.svg)](https://scan.coverity.com/projects/3946)

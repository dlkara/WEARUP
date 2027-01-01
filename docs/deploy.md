# 운영 배포와 백업

서버 한 대에서 앱과 HTTPS 프록시(Caddy)를 Docker로 실행한다. DB는 AWS RDS처럼 따로 준비한 MySQL 8을 사용한다.

## 처음 한 번

1. 서버에 Docker와 Git을 설치하고, 방화벽에서 80·443 포트를 연다. 도메인은 서버 IP로 연결한다.
2. 홈 폴더에 저장소를 받고 설정을 만든다.

   ```bash
   git clone https://github.com/dlkara/WEARUP-secure.git ~/WEARUP
   cd ~/WEARUP
   cp deploy/.env.prod.example deploy/.env.prod
   chmod 600 deploy/.env.prod
   ```

3. `deploy/.env.prod`의 도메인, DB, 소셜 로그인 값을 채운다.
4. 비어 있는 DB에 테이블을 만들고 배포한다. HTTPS 인증서는 자동으로 발급된다.

   ```bash
   ./deploy/init-db.sh
   ./deploy/deploy.sh
   ```

5. 화면에서 회원으로 가입한 뒤 DB에서 관리자로 바꾼다. 방법은 [5단계 안내](../verification/phase-5/README.md)에 있다.

## 새 버전 배포

`ERD/migration/`에 새 SQL이 있으면 **배포 전에** 먼저 실행한다.

```bash
cd ~/WEARUP && git pull && ./deploy/deploy.sh
```

배포 전에 자동으로 백업하고, 새 버전이 정상으로 뜨지 않으면 이전 버전으로 되돌린다. DB 변경은 되돌리지 않는다. 배포하는 동안 1분 정도 접속이 끊긴다.

GitHub의 Actions → `deploy` → `Run workflow`로도 배포할 수 있다. `production` 환경에 아래 비밀 값을 먼저 등록한다.

| 이름 | 값 |
|---|---|
| `DEPLOY_HOST`, `DEPLOY_USER` | 서버 주소와 접속 계정 |
| `DEPLOY_SSH_KEY` | 배포 전용 SSH 개인 키 |
| `DEPLOY_KNOWN_HOSTS` | `ssh-keyscan 서버주소` 결과. 서버의 실제 지문과 같은지 확인 후 등록 |

## 백업과 복구

`crontab -e`에 등록하면 매일 새벽 4시에 백업한다. 14일이 지난 백업은 지운다.

```cron
0 4 * * * $HOME/WEARUP/deploy/backup.sh >> $HOME/wearup-backup.log 2>&1
```

백업은 같은 서버의 `deploy/backups/`에 저장되므로, 서버가 고장 나면 함께 사라진다. S3 같은 다른 곳에도 복사해 둔다. 회원 정보가 들어 있으니 접근 권한을 제한한다.

```bash
./deploy/restore.sh 20260101-040000
```

복구하기 전에 현재 상태를 한 번 더 백업한다.

## 상태 확인

```bash
docker compose -p wearup ps
docker compose -p wearup logs --tail 100 app
```

앱과 DB 연결을 10초마다 확인해 `healthy` 또는 `unhealthy`로 표시한다. 앱이 종료되면 자동으로 다시 시작한다. 장애 알림을 받으려면 외부 모니터링 서비스에서 `https://도메인/login`을 확인하도록 등록한다.

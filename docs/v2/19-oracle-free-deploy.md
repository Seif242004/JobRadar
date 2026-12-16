# 19 · Put JobRadar online for free on Oracle Cloud

One Oracle Cloud **Always Free** VM runs the whole app (all services, database, Kafka, the AI
agent) at a real HTTPS address. After this one-time setup, every push that passes CI goes live by
itself within about 5 minutes. No terminal is needed. Allow about 30 minutes, most of it waiting.

Facts checked against Oracle's documentation on 2026-12-16:

- Always Free Ampere A1 is **2 OCPUs and 12 GB of memory** per account (Oracle halved it from 4 and
  24 on June 15, 2026). JobRadar uses exactly that.
- Also free: 200 GB of block storage (the boot volume counts), 10 TB of outbound data a month,
  and one public IPv4 address per VM.
- Oracle asks for a card to confirm who you are: a credit card, or a debit card that works like one
  (not PIN debit, prepaid or virtual cards). It may place a temporary authorization hold, which
  the bank removes in about 3 to 5 days; Oracle states these holds are not charges.
- Always Free resources keep running after the 30-day trial ends. You are only ever charged for
  usage beyond Always Free **on a paid (Pay As You Go) account**.

## Stay free: three rules

1. **Never click "Upgrade to Pay As You Go"** (or "Upgrade your account"), even when Oracle
   suggests it for capacity errors. A Free Tier account cannot run up a bill.
2. **Only create things marked "Always Free-eligible"** in the console. During the 30-day trial the
   console also offers paid shapes paid for by trial credit; those are deleted when the trial ends.
3. **Keep the budget alert** from step 2, so any charge at all emails you at once.

## 1. Create the account

1. Go to oracle.com/cloud/free and choose **Start for free**.
2. Account type: **Individual**. Use your own name, email and phone; the card must be in your name.
3. **Home region: Germany Central (Frankfurt) if the sign-up offers it.** It cannot be changed
   later. Frankfurt has three availability domains, which makes free Arm capacity easier to get.
   Oracle only offers some regions per country (from Egypt it may not offer Frankfurt); then pick
   the nearest one it does offer, such as UAE East (Dubai) or Saudi Arabia West (Jeddah). Those
   have one availability domain, so expect to retry "Out of capacity" (section 3) more often.
4. Finish the email, phone and card checks. Wait for the "Your account is ready" email (it can take
   up to an hour) and sign in.

## 2. Set a budget alert (2 minutes)

1. Menu (☰) → **Billing & Cost Management** → **Budgets** → **Create Budget**.
2. Name `free-guard`, target your root compartment, schedule **Monthly**, amount **1**.
3. Alert rule: type **Actual spend**, threshold **Percentage of budget**, **1**, and your email.
4. **Create**. Any spend above about one cent now emails you. Expected spend is zero.

## 3. Create the VM

On a laptop is easier than on a phone, because you paste a file.

1. Menu → **Compute** → **Instances** → **Create instance**. Name it `jobradar`.
2. **Image and shape** → **Edit**:
   - **Change image** → **Ubuntu** → **Canonical Ubuntu 24.04** (not "Minimal") → **Select image**.
   - **Change shape** → **Ampere** → **VM.Standard.A1.Flex** → OCPUs **2**, memory **12 GB**.
     Check that it says **Always Free-eligible** → **Select shape**.
3. **Networking**: keep **Create new virtual cloud network** and **Create new public subnet**, and
   keep **Automatically assign public IPv4 address** on.
4. **Add SSH keys**: choose **Generate a key pair for me** and **Save private key**. Keep that file
   to yourself; you only need it if something has to be fixed by hand. Never send it to anyone.
5. **Boot volume**: leave the default size (about 47 GB, inside the free 200 GB).
6. **Show advanced options** → **Management** → **Paste cloud-init script**. Paste the whole of
   `deploy/oracle/cloud-init.yaml` from the repository (raw file:
   `https://raw.githubusercontent.com/Seif242004/JobRadar/main/deploy/oracle/cloud-init.yaml`).
   Then edit the three lines marked `EDIT` in the pasted text:
   - `ADMIN_EMAIL`: the email you will sign in to JobRadar with.
   - `ADMIN_PASSWORD`: a **new** password for JobRadar only, 12+ characters, letters, digits, `-`
     and `_` only. It is stored in your instance's settings, visible only to your Oracle account.
   - `ACME_EMAIL`: the same email is fine.
   Optional: paste a free Gemini or Groq key so the AI agent gives real answers (it uses a
   built-in offline model until then), and a JSearch key for Google for Jobs (see
   [18](18-job-sources.md)). Keys pasted here stay in the instance's settings, which only your
   Oracle account can see; never commit them.
7. **Create**.

### If it says "Out of capacity for shape VM.Standard.A1.Flex"

This means Frankfurt has no free Arm machines at that moment. It is common and temporary.

1. Go back to **Placement**, pick another **availability domain** (AD-1, AD-2, AD-3) and create
   again. Try each.
2. Still full: try **1 OCPU and 12 GB**, which fits on more hosts. It runs JobRadar a little slower,
   and you can raise it to 2 OCPUs later from the instance page (**Edit** → shape) when capacity
   frees up.
3. Try again a few hours later; early mornings in Europe usually work best.
4. Do **not** upgrade to Pay As You Go to get around it.

## 4. Open the web ports (2 minutes)

1. On the instance page, under **Primary VNIC**, open the **subnet** link → **Security** (or
   **Security Lists**) → **Default Security List for vcn-…**.
2. **Add Ingress Rules**: source CIDR `0.0.0.0/0`, IP protocol **TCP**, destination port **80** →
   **Add Ingress Rules**.
3. Repeat for destination port **443**.

The VM's own firewall is opened by the setup script.

## 5. Open the app

1. Wait about 15 minutes after the instance shows **Running**; it is installing Docker and
   starting every service.
2. Copy the **Public IP address** from the instance page, for example `141.147.10.20`.
3. Open `https://141-147-10-20.sslip.io`: your IP with dashes instead of dots, then `.sslip.io`.
   This free name points at your IP and gets a real HTTPS certificate automatically.
4. Sign in with the `ADMIN_EMAIL` and `ADMIN_PASSWORD` you set.

That address is the one to put on your CV. To use your own domain later, point it at the IP, set
`DOMAIN` in `/etc/jobradar/settings.env` and run `deploy/oracle/bootstrap.sh` again (see the last
section).

## How it keeps running for free

- **Updates:** `jobradar-update.timer` checks every 5 minutes for the newest commit whose *Images*
  workflow passed on GitHub, and moves the VM to exactly that commit. A push that is still building,
  or failed, is never deployed. Nothing to do on your side.
- **Idle reclaim:** Oracle may reclaim an Always Free VM if, over 7 days, its CPU (95th percentile),
  network *and* memory use all stay under 20%. JobRadar keeps far more than 20% of the 12 GB in use
  all the time, so it never meets all three. Nothing fake is run to look busy.
- **Account activity:** Oracle may suspend accounts left idle for 30 days or more. Signing in to the
  Oracle console once a month removes any doubt.
- **After the 30-day trial:** Oracle emails that the trial ended. Do nothing. The VM, being Always
  Free, keeps running.
- **Backups:** a nightly database dump is kept on the VM for 7 days (`/var/backups/jobradar`).

## Changing a setting later (optional, needs the saved key)

```bash
ssh -i <your-private-key> ubuntu@<public-ip>
sudo nano /opt/jobradar/.env                         # app settings and API keys
sudo bash /opt/jobradar/deploy/oracle/update.sh --force

sudo nano /etc/jobradar/settings.env                 # domain or branch
sudo bash /opt/jobradar/deploy/oracle/bootstrap.sh
```

The setup log is `/var/log/jobradar-bootstrap.log`; update runs are in
`journalctl -u jobradar-update`.

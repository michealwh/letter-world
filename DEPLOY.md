# Deploying Letter World to AWS

Letter World runs on one EC2 instance using k3s, a lightweight version of Kubernetes. The instance runs three copies of the game server, Redis, Prometheus and Grafana.

## 1. Create the server

In the AWS console, create an EC2 instance:

- Ubuntu 24.04, t3.medium, 30 GB disk
- Security group: allow ports 80 and 443 from anywhere (the game), and ports 22 and 6443 from your IP only (SSH and Kubernetes)
- Attach an Elastic IP so the address stays the same after a restart

## 2. Install k3s

SSH into the instance and install k3s:

```bash
ssh ubuntu@<your-elastic-ip>
curl -sfL https://get.k3s.io | sh -s - server --tls-san <your-elastic-ip> --write-kubeconfig-mode 644
```

To run kubectl from your own computer, copy the cluster config down and point it at the server:

```bash
ssh ubuntu@<your-elastic-ip> cat /etc/rancher/k3s/k3s.yaml | sed "s/127.0.0.1/<your-elastic-ip>/" > kubeconfig
export KUBECONFIG=$PWD/kubeconfig
kubectl get nodes    # should show one node, Ready
```

## 3. Build the game image

Build the server as a Docker image and push it to GitHub's container registry:

```bash
docker buildx build --platform linux/amd64 -t ghcr.io/<your-github-user>/letter-world:0.2.0 --push server
```

Then put that image name and tag under `images:` in `deploy/kustomization.yaml`, and make the image public on GitHub so the cluster can download it.

## 4. Deploy

```bash
kubectl apply -f deploy/k8s/namespaces.yaml
kubectl -n monitoring create secret generic grafana-admin --from-literal=password=<choose-a-password>
kubectl -n letter-world create secret generic openai --from-literal=api-key=<your-openai-key>   # optional, for note ideas
kubectl apply -k deploy
```

Open `http://<your-elastic-ip>` to play.

## Checking on it

```bash
kubectl -n letter-world get pods                          # the game, Redis
kubectl -n letter-world logs -l app=game -f               # game server logs
kubectl -n monitoring port-forward svc/grafana 3000:3000  # Grafana at http://localhost:3000
```

Redis saves notes to the server's disk every second, so they survive restarts.

## Shutting it down

In the AWS console, terminate the instance and release the Elastic IP.
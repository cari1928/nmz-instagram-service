#!/bin/bash
# Runs inside LocalStack once it is ready (ready.d hook). Idempotent.
set -e
BUCKET=media

awslocal s3api head-bucket --bucket "$BUCKET" 2>/dev/null || awslocal s3 mb "s3://$BUCKET"

# originals/* stays private (no policy statement); renditions/* is anonymous read-only
awslocal s3api put-bucket-policy --bucket "$BUCKET" --policy '{
  "Version": "2012-10-17",
  "Statement": [{
    "Sid": "PublicReadRenditions",
    "Effect": "Allow",
    "Principal": "*",
    "Action": "s3:GetObject",
    "Resource": "arn:aws:s3:::media/renditions/*"
  }]
}'
echo "bucket $BUCKET ready"

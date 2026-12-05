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
# The browser (FE dev server) PUTs straight to the pre-signed URL
awslocal s3api put-bucket-cors --bucket "$BUCKET" --cors-configuration '{
  "CORSRules": [{
    "AllowedOrigins": ["http://localhost:5173"],
    "AllowedMethods": ["PUT", "GET"],
    "AllowedHeaders": ["*"]
  }]
}'
echo "bucket $BUCKET ready"
